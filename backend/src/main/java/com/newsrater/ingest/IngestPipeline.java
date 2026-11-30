package com.newsrater.ingest;

import com.newsrater.ingest.fetch.AtomFeedParser;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.FixtureParser;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import com.newsrater.ingest.fetch.IngestFetchException;
import com.newsrater.ingest.fetch.NewsSitemapParser;
import com.newsrater.ingest.fetch.RssFeedParser;
import com.newsrater.ingest.RawPayloadStore.StoredDocument;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Acquires the lease, opens the run, fetches, then calls {@link IngestPageWriter}.
 * This bean is not transactional. HTTP stays outside the page transaction.
 */
@Service
public class IngestPipeline {

    private static final Logger log = LoggerFactory.getLogger(IngestPipeline.class);

    private final IngestSettings settings;
    private final JdbcTemplate jdbc;
    private final IngestLeaseService leases;
    private final IngestPageWriter writer;
    private final RawPayloadStore raw;
    private final HttpsFetchClient client;
    private final RssFeedParser rss;
    private final AtomFeedParser atom;
    private final NewsSitemapParser newsSitemap;
    private final FixtureParser fixtures;
    private final String holder = "ingest-" + UUID.randomUUID();

    public IngestPipeline(IngestSettings settings, JdbcTemplate jdbc, IngestLeaseService leases,
                          IngestPageWriter writer, RawPayloadStore raw, HttpsFetchClient client,
                          RssFeedParser rss, AtomFeedParser atom, NewsSitemapParser newsSitemap,
                          FixtureParser fixtures) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.leases = leases;
        this.writer = writer;
        this.raw = raw;
        this.client = client;
        this.rss = rss;
        this.atom = atom;
        this.newsSitemap = newsSitemap;
        this.fixtures = fixtures;
    }

    public List<String> dueSourceCodes() {
        return jdbc.queryForList("""
                SELECT source_code FROM ingest.dim_source
                WHERE is_current = TRUE AND enabled = TRUE AND approved = TRUE AND reviewed_at IS NOT NULL
                ORDER BY source_code
                """, String.class);
    }

    public void recoverOutstanding() {
        for (StoredDocument document : raw.unapplied()) {
            reapply(document);
        }
    }

    public void runOne(String sourceCode) {
        SourceRow source = load(sourceCode);
        if (source == null) {
            return;
        }
        Grant grant = grantFor(source.publisherCode());
        var acquired = leases.acquire(source.code(), holder, settings.getLeaseFor());
        if (acquired.isEmpty()) {
            return;
        }
        LeaseTicket ticket = acquired.get();
        Long runKey = null;
        try {
            runKey = writer.openRun(ticket);
            if ("FIXTURE".equals(source.kind())) {
                byte[] body = fixtures.read(source.endpoint());
                long rawKey = store(source, runKey, grant, body, null, null, null);
                applyWithRetry(page(source, ticket, runKey, grant.permissionKey(), null, null, null,
                        fixtures.items(body)));
                raw.markApplied(rawKey);
            } else {
                fetchLive(source, ticket, runKey, grant);
            }
            writer.close(runKey, "SUCCEEDED");
        } catch (StaleFenceException ex) {
            closeFailed(runKey);
        } catch (RuntimeException ex) {
            if (runKey != null) {
                log.warn("ingest.fetch.fail run_key={} source_code={}", runKey, sourceCode);
            }
            closeFailed(runKey);
        } finally {
            leases.release(ticket);
        }
    }

    private void fetchLive(SourceRow source, LeaseTicket ticket, long runKey, Grant grant) {
        Cursor cursor = cursor(source.code());
        boolean archive = "ATOM_ARCHIVE".equals(source.kind());
        FetchResponse response = client.get(
                source.endpoint(),
                archive ? null : cursor.etag(),
                archive ? null : cursor.lastModified(),
                credential(source));
        if (response.notModified()) {
            return;
        }
        if (response.status() >= 400) {
            throw new IngestFetchException("http-status");
        }
        String etag = archive ? null : response.etag();
        String modified = archive ? null : response.lastModified();
        String archiveUrl = archive ? response.finalUrl() : null;
        long rawKey = store(source, runKey, grant, response.body(), etag, modified, archiveUrl);
        List<PreparedItem> items = items(source, response.body(), response.finalUrl());
        applyWithRetry(page(source, ticket, runKey, grant.permissionKey(), etag, modified, archiveUrl, items));
        raw.markApplied(rawKey);
    }

    private void reapply(StoredDocument document) {
        SourceRow source = load(document.sourceCode());
        if (source == null) {
            return;
        }
        var acquired = leases.acquire(source.code(), holder, settings.getLeaseFor());
        if (acquired.isEmpty()) {
            return;
        }
        LeaseTicket ticket = acquired.get();
        Long runKey = null;
        try {
            runKey = writer.openRun(ticket);
            List<PreparedItem> items = items(source, document.body(), source.endpoint());
            applyWithRetry(page(source, ticket, runKey, document.permissionKey(),
                    document.etag(), document.lastModified(), document.archiveUrl(), items));
            raw.markApplied(document.rawPayloadKey());
            writer.close(runKey, "SUCCEEDED");
        } catch (RuntimeException ex) {
            if (runKey != null) {
                log.warn("ingest.fetch.fail run_key={} source_code={}", runKey, document.sourceCode());
            }
            closeFailed(runKey);
        } finally {
            leases.release(ticket);
        }
    }

    private long store(SourceRow source, long runKey, Grant grant, byte[] body,
                       String etag, String lastModified, String archiveUrl) {
        if (grant.expiresAt() == null) {
            return -1;
        }
        return raw.commit(source.code(), runKey, grant.permissionKey(), body, grant.expiresAt(),
                etag, lastModified, archiveUrl);
    }

    private void applyWithRetry(PreparedPage page) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                writer.apply(page);
                return;
            } catch (DataIntegrityViolationException ex) {
                last = ex;
            }
        }
        if (last != null) {
            throw last;
        }
    }

    private List<PreparedItem> items(SourceRow source, byte[] body, String base) {
        if ("FIXTURE".equals(source.kind())) {
            return fixtures.items(body);
        }
        if ("ATOM".equals(source.kind()) || "ATOM_ARCHIVE".equals(source.kind())) {
            return atom.items(body, base);
        }
        if ("NEWS_SITEMAP".equals(source.kind())) {
            return newsSitemap.items(body, base, excludePaths(source.code()));
        }
        return rss.items(body, base);
    }

    private List<String> excludePaths(String sourceCode) {
        IngestSettings.SourceSpec spec = sourceSpec(sourceCode);
        if (spec == null || spec.getExcludePaths() == null) {
            return List.of();
        }
        return spec.getExcludePaths();
    }

    private PreparedPage page(SourceRow source, LeaseTicket ticket, long runKey, Long permissionKey,
                              String etag, String lastModified, String archiveUrl, List<PreparedItem> items) {
        IngestSettings.SourceSpec spec = sourceSpec(source.code());
        return new PreparedPage(
                source.code(), source.publisherCode(), runKey, ticket.holder(), ticket.generation(),
                permissionKey, etag, lastModified, archiveUrl, items,
                spec == null ? null : spec.getPermittedFields(),
                spec == null ? null : spec.getRequireHost(),
                spec == null ? null : spec.getRequirePath());
    }

    private IngestSettings.SourceSpec sourceSpec(String sourceCode) {
        for (IngestSettings.SourceSpec spec : settings.getSources()) {
            if (sourceCode.equals(spec.getCode())) {
                return spec;
            }
        }
        return null;
    }

    private SourceRow load(String sourceCode) {
        var rows = jdbc.query("""
                SELECT source_code, publisher_code, kind, endpoint, credential_env
                FROM ingest.dim_source
                WHERE source_code = ? AND is_current = TRUE AND enabled = TRUE
                  AND approved = TRUE AND reviewed_at IS NOT NULL
                """,
                (rs, n) -> new SourceRow(
                        rs.getString("source_code"),
                        rs.getString("publisher_code"),
                        rs.getString("kind"),
                        rs.getString("endpoint"),
                        rs.getString("credential_env")),
                sourceCode);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Grant grantFor(String publisherCode) {
        Instant now = Instant.now();
        var overrides = jdbc.query("""
                SELECT permission_key, expires_at FROM ingest.dim_permission
                WHERE is_current = TRUE AND publisher_code = ?
                  AND (expires_at IS NULL OR expires_at > ?)
                ORDER BY permission_key DESC
                FETCH FIRST 1 ROW ONLY
                """,
                (rs, n) -> new Grant(rs.getLong("permission_key"),
                        readInstant(rs.getObject("expires_at", OffsetDateTime.class))),
                publisherCode, SqlTime.ts(now));
        if (!overrides.isEmpty()) {
            return overrides.get(0);
        }
        var defaults = jdbc.query("""
                SELECT permission_key, expires_at FROM ingest.dim_permission
                WHERE is_current = TRUE AND publisher_code IS NULL
                  AND (expires_at IS NULL OR expires_at > ?)
                ORDER BY permission_key DESC
                FETCH FIRST 1 ROW ONLY
                """,
                (rs, n) -> new Grant(rs.getLong("permission_key"),
                        readInstant(rs.getObject("expires_at", OffsetDateTime.class))),
                SqlTime.ts(now));
        return defaults.isEmpty() ? new Grant(null, null) : defaults.get(0);
    }

    private Cursor cursor(String sourceCode) {
        var rows = jdbc.query("""
                SELECT etag, last_modified, archive_url
                FROM ingest.ops_source_checkpoint WHERE source_code = ?
                """,
                (rs, n) -> new Cursor(rs.getString("etag"), rs.getString("last_modified"),
                        rs.getString("archive_url")),
                sourceCode);
        return rows.isEmpty() ? new Cursor(null, null, null) : rows.get(0);
    }

    private static Map<String, String> credential(SourceRow source) {
        if (source.credentialEnv() == null || source.credentialEnv().isBlank()) {
            return Map.of();
        }
        String secret = System.getenv(source.credentialEnv());
        if (secret == null || secret.isBlank()) {
            return Map.of();
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + secret);
        return headers;
    }

    private void closeFailed(Long runKey) {
        if (runKey == null) {
            return;
        }
        try {
            writer.close(runKey, "FAILED");
        } catch (RuntimeException ignored) {
            // The acquire path may already have closed this run.
        }
    }

    private static Instant readInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private record SourceRow(String code, String publisherCode, String kind, String endpoint, String credentialEnv) {
    }

    private record Grant(Long permissionKey, Instant expiresAt) {
    }

    private record Cursor(String etag, String lastModified, String archiveUrl) {
    }
}
