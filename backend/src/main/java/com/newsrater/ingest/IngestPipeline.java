package com.newsrater.ingest;

import com.newsrater.ingest.fetch.AtomFeedParser;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.FixtureParser;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import com.newsrater.ingest.fetch.IngestFetchException;
import com.newsrater.ingest.fetch.NewsSitemapParser;
import com.newsrater.ingest.fetch.RssFeedParser;
import com.newsrater.ingest.RawPayloadStore.StoredDocument;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final Duration[] RETRY_WAITS = {
            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4)
    };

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
    private final Map<String, Instant> backoffUntil = new ConcurrentHashMap<>();
    private Clock clock = Clock.systemUTC();
    private Sleeper sleeper = delay -> Thread.sleep(delay.toMillis());

    /** Test seam. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    /** Test seam. */
    void setSleeper(Sleeper sleeper) {
        this.sleeper = sleeper;
    }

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
        List<String> codes = jdbc.queryForList("""
                SELECT source_code FROM ingest.dim_source
                WHERE is_current = TRUE AND enabled = TRUE AND approved = TRUE AND reviewed_at IS NOT NULL
                ORDER BY source_code
                """, String.class);
        Instant now = clock.instant();
        codes.removeIf(code -> inBackoff(code, now) || insideMinInterval(code, now));
        return codes;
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
            closeFailed(runKey, "stale-fence");
        } catch (RuntimeException ex) {
            if (runKey != null) {
                log.warn("ingest.fetch.fail run_key={} source_code={} code={}",
                        runKey, sourceCode, failCode(ex));
            }
            closeFailed(runKey, failCode(ex));
        } finally {
            leases.release(ticket);
        }
    }

    private void fetchLive(SourceRow source, LeaseTicket ticket, long runKey, Grant grant) {
        if (source.endpoint() == null || source.endpoint().isBlank()) {
            throw new IngestFetchException("blank-endpoint");
        }
        Cursor cursor = cursor(source.code());
        boolean archive = "ATOM_ARCHIVE".equals(source.kind());
        FetchResponse response = fetchRetrying(
                source,
                archive ? null : cursor.etag(),
                archive ? null : cursor.lastModified());
        backoffUntil.remove(source.code());
        if (response.notModified()) {
            return;
        }
        if (response.status() >= 400) {
            throw new IngestFetchException("http-" + response.status());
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
                log.warn("ingest.fetch.fail run_key={} source_code={} code={}",
                        runKey, document.sourceCode(), failCode(ex));
            }
            closeFailed(runKey, failCode(ex));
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
                spec == null ? null : spec.getRequirePath(),
                spec != null && spec.isPoliticsScope(),
                spec != null && spec.isSectionFeed(),
                spec != null && spec.isPoliticsPath());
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

    /**
     * One fetch retries HTTP 429 and 503 three times, at 1s, 2s, and 4s.
     * Other statuses, including other 4xx responses, are returned immediately.
     * A 429 that survives the retries skips later polls until Retry-After, or 15 minutes.
     * A 503 does not.
     */
    private FetchResponse fetchRetrying(SourceRow source, String etag, String modified) {
        FetchResponse response = null;
        for (int attempt = 0; attempt <= RETRY_WAITS.length; attempt++) {
            if (attempt > 0) {
                pause(RETRY_WAITS[attempt - 1]);
            }
            response = client.get(source.endpoint(), etag, modified, credential(source));
            int status = response.status();
            if (status != 429 && status != 503) {
                return response;
            }
        }
        if (response.status() == 429) {
            backoffUntil.put(source.code(), backoffDeadline(response));
        }
        throw new IngestFetchException("http-" + response.status());
    }

    private void pause(Duration delay) {
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IngestFetchException("fetch-failed");
        }
    }

    private Instant backoffDeadline(FetchResponse response) {
        Instant now = clock.instant();
        String header = response.retryAfter();
        if (header == null || header.isBlank()) {
            return now.plus(Duration.ofMinutes(15));
        }
        String value = header.trim();
        if (!value.isEmpty() && value.chars().allMatch(Character::isDigit)) {
            try {
                return now.plusSeconds(Long.parseLong(value));
            } catch (NumberFormatException ex) {
                return now.plus(Duration.ofMinutes(15));
            }
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException ex) {
            return now.plus(Duration.ofMinutes(15));
        }
    }

    private boolean inBackoff(String code, Instant now) {
        Instant until = backoffUntil.get(code);
        if (until == null) {
            return false;
        }
        if (now.isBefore(until)) {
            return true;
        }
        backoffUntil.remove(code, until);
        return false;
    }

    private boolean insideMinInterval(String code, Instant now) {
        IngestSettings.SourceSpec spec = sourceSpec(code);
        Duration interval = spec == null ? null : spec.getMinInterval();
        if (interval == null || interval.isZero() || interval.isNegative()) {
            return false;
        }
        Instant finished = latestSuccess(code);
        return finished != null && now.isBefore(finished.plus(interval));
    }

    private Instant latestSuccess(String sourceCode) {
        var rows = jdbc.query("""
                SELECT finished_at FROM ingest.fact_ingestion_run
                WHERE source_code = ? AND status = 'SUCCEEDED' AND finished_at IS NOT NULL
                ORDER BY finished_at DESC
                FETCH FIRST 1 ROW ONLY
                """,
                (rs, n) -> readInstant(rs.getObject("finished_at", OffsetDateTime.class)),
                sourceCode);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String failCode(RuntimeException ex) {
        if (ex instanceof IngestFetchException) {
            String code = ex.getMessage();
            return code == null || code.isBlank() ? "fetch-failed" : code;
        }
        return ex.getClass().getSimpleName();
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

    private void closeFailed(Long runKey, String failureCode) {
        if (runKey == null) {
            return;
        }
        try {
            writer.close(runKey, "FAILED", failureCode);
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

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration delay) throws InterruptedException;
    }
}
