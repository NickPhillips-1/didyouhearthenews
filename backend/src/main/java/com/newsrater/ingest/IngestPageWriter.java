package com.newsrater.ingest;

import com.newsrater.model.DateKeys;
import com.newsrater.service.DomainUtil;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link #apply} is the one transaction for a fetched document: items, observations,
 * mutation audits, and the fenced cursor. {@link #close} is a later transaction.
 * Callers must not wrap these methods in a transaction on this class.
 */
@Service
public class IngestPageWriter {

    private static final Logger log = LoggerFactory.getLogger(IngestPageWriter.class);

    private final JdbcTemplate jdbc;
    private final IngestAudit audit;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final AtomicBoolean failNextCheckpoint = new AtomicBoolean();

    public IngestPageWriter(
            JdbcTemplate jdbc, ApplicationEventPublisher events, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.audit = new IngestAudit(jdbc);
        this.events = events;
        this.transactions = new TransactionTemplate(transactions);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Test seam. The next apply writes the checkpoint, then rolls the transaction back. */
    public void failNextCheckpoint() {
        failNextCheckpoint.set(true);
    }

    @Transactional
    public long openRun(LeaseTicket ticket) {
        Instant now = Instant.now();
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.fact_ingestion_run (
                        source_code, status, started_at, inserted_at, updated_at,
                        inserted_by, updated_by, record_version, correlation_id)
                    VALUES (?, 'OPEN', ?, ?, ?, 'ingest', 'ingest', 1, ?)
                    """, new String[]{"run_key"});
            ps.setString(1, ticket.sourceCode());
            ps.setObject(2, SqlTime.ts(now).getValue());
            ps.setObject(3, SqlTime.ts(now).getValue());
            ps.setObject(4, SqlTime.ts(now).getValue());
            String correlation = com.newsrater.audit.ActivityCorrelation.get();
            if (correlation == null || correlation.isBlank()) {
                ps.setNull(5, java.sql.Types.VARCHAR);
            } else {
                ps.setString(5, correlation);
            }
            return ps;
        }, keys);
        long runKey = generated(keys);
        int held = jdbc.update("""
                UPDATE ingest.ops_source_lease
                SET run_key = ?, updated_at = ?, updated_by = 'ingest', record_version = record_version + 1
                WHERE source_code = ? AND holder = ? AND lease_generation = ?
                """,
                runKey, SqlTime.ts(now), ticket.sourceCode(), ticket.holder(), ticket.generation());
        if (held != 1) {
            throw new StaleFenceException("lease lost before the run opened");
        }
        jdbc.update("""
                UPDATE ingest.ops_source_checkpoint
                SET run_key = ?, updated_at = ?, updated_by = 'ingest', record_version = record_version + 1
                WHERE source_code = ?
                """,
                runKey, SqlTime.ts(now), ticket.sourceCode());
        return runKey;
    }

    /**
     * Commits the page, then publishes. Clustering runs only after that commit has released its resources.
     * Once the page has committed this method does not throw: a failing listener is logged, and the
     * caller's retry never applies a committed page a second time.
     */
    public void apply(PreparedPage incoming) {
        transactions.executeWithoutResult(status -> write(incoming));
        try {
            events.publishEvent(new IngestPageApplied(incoming.sourceCode()));
        } catch (RuntimeException ex) {
            log.warn("ingest.page.listener.fail run_key={} source_code={} code={}",
                    incoming.runKey(), incoming.sourceCode(), ex.getClass().getSimpleName());
        }
    }

    private void write(PreparedPage incoming) {
        PreparedPage page = PageValidator.validate(dropOutOfScope(incoming));
        Instant now = Instant.now();
        Set<String> domains = domains(page.publisherCode());
        for (PreparedItem item : page.items()) {
            if (item.rejected()) {
                reject(page, item, now);
            } else {
                upsert(page, item, domains, now);
            }
        }
        writeCheckpoint(page, now);
        if (failNextCheckpoint.compareAndSet(true, false)) {
            throw new IllegalStateException("checkpoint statement failed");
        }
    }

    @Transactional
    public void close(long runKey, String status) {
        close(runKey, status, null);
    }

    /** Closes an open run. {@code failureCode} is stored for a failed run and is null otherwise. */
    @Transactional
    public void close(long runKey, String status, String failureCode) {
        Instant now = Instant.now();
        String source = jdbc.queryForObject(
                "SELECT source_code FROM ingest.fact_ingestion_run WHERE run_key = ?",
                String.class, runKey);
        int updated = count(runKey, "UPDATED");
        int unchanged = count(runKey, "UNCHANGED");
        int rejected = count(runKey, "REJECT");
        int rows = jdbc.update("""
                UPDATE ingest.fact_ingestion_run
                SET status = ?,
                    finished_at = ?,
                    updated_count = ?,
                    unchanged_count = ?,
                    reject_count = ?,
                    failure_code = ?,
                    updated_at = ?,
                    updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE run_key = ? AND status = 'OPEN'
                """,
                status, SqlTime.ts(now), updated, unchanged, rejected, failureCode, SqlTime.ts(now), runKey);
        if (rows == 1) {
            log.info("ingest.run run_key={} source_code={}", runKey, source);
            Integer inserted = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ingest.dim_article WHERE run_key = ?", Integer.class, runKey);
            events.publishEvent(new IngestRunClosed(
                    runKey, source, status, inserted == null ? 0 : inserted, failureCode, now));
        }
    }

    /** A scope miss is omitted. It is not an observation and it is not a REJECT. */
    private PreparedPage dropOutOfScope(PreparedPage incoming) {
        if (!incoming.politicsScope()) {
            return incoming;
        }
        List<PreparedItem> kept = new ArrayList<>();
        int dropped = 0;
        for (PreparedItem item : incoming.items()) {
            if (item.rejected() || UsPoliticsScope.keep(item, incoming.sectionFeed(), incoming.politicsPath())) {
                kept.add(item);
            } else {
                dropped++;
            }
        }
        if (dropped == 0) {
            return incoming;
        }
        log.info("ingest.scope.drop count={} source_code={}", dropped, incoming.sourceCode());
        return incoming.withItems(List.copyOf(kept));
    }

    private void upsert(PreparedPage page, PreparedItem item, Set<String> domains, Instant now) {
        String canonical = canonical(item.canonicalUrl(), domains);
        BridgeRow bridge = findBridge(page.sourceCode(), item.dedupKey());
        if (bridge != null) {
            boolean changed = updateFact(bridge.articleKey(), bridge.permissionKey(), item, page, now);
            touchBridge(bridge.bridgeKey(), bridge.articleKey(), page, now, changed);
            observe(page, item.dedupKey(), changed ? "UPDATED" : "UNCHANGED", null, bridge.articleKey(), now);
            return;
        }
        Long existing = canonical == null ? null : findArticle(page.publisherCode(), canonical);
        if (existing != null) {
            boolean changed = updateFact(existing, page.permissionKey(), item, page, now);
            mergeBridge(page, item, existing, now);
            if (!changed) {
                audit.write("ingest.bridge_article_source", existing, "INSERT", "dedup_key",
                        item.dedupKey(), now, page.runKey(), page.sourceCode());
            }
            observe(page, item.dedupKey(), "UPDATED", null, existing, now);
            return;
        }
        long articleKey = insertDimension(page, canonical, now);
        insertFact(page, item, articleKey, now);
        mergeBridge(page, item, articleKey, now);
        auditInserts(page, item, articleKey, now);
        observe(page, item.dedupKey(), "UPDATED", null, articleKey, now);
    }

    private boolean updateFact(long articleKey, Long permissionKey, PreparedItem item,
                               PreparedPage page, Instant now) {
        FactRow fact = loadFact(articleKey);
        boolean older = fact.contentUpdatedAt() != null
                && (item.contentUpdatedAt() == null || item.contentUpdatedAt().isBefore(fact.contentUpdatedAt()));
        if (older) {
            return false;
        }
        String headline = masked(page, "headline", incoming(fact.headline(), item.headline()));
        String excerpt = masked(page, "excerpt", incoming(fact.excerpt(), item.excerpt()));
        String imageUrl = masked(page, "image_url", incoming(fact.imageUrl(), item.imageUrl()));
        String byline = masked(page, "byline", incoming(fact.byline(), item.byline()));
        String body = masked(page, "body", incoming(fact.body(), item.body()));
        boolean any = false;
        any |= replace(page, articleKey, "headline", fact.headline(), headline, now);
        any |= replace(page, articleKey, "excerpt", fact.excerpt(), excerpt, now);
        any |= replace(page, articleKey, "image_url", fact.imageUrl(), imageUrl, now);
        any |= replace(page, articleKey, "byline", fact.byline(), byline, now);
        any |= replace(page, articleKey, "body", fact.body(), body, now);
        if (!any) {
            return false;
        }
        jdbc.update("""
                UPDATE ingest.fact_article
                SET headline = ?,
                    excerpt = ?,
                    image_url = ?,
                    byline = ?,
                    body = ?,
                    content_updated_at = COALESCE(?, content_updated_at),
                    published_at = COALESCE(?, published_at),
                    published_date_key = COALESCE(?, published_date_key),
                    permission_key = COALESCE(permission_key, ?),
                    updated_at = ?,
                    updated_by = 'ingest',
                    run_key = ?,
                    record_version = record_version + 1
                WHERE article_key = ?
                """,
                headline, excerpt, imageUrl, byline, body,
                SqlTime.ts(item.contentUpdatedAt()), SqlTime.ts(item.publishedAt()), dateKey(item.publishedAt()),
                permissionKey, SqlTime.ts(now), page.runKey(), articleKey);
        return true;
    }

    /** A null incoming field leaves the stored text in place. */
    private static String incoming(String current, String next) {
        return next == null ? current : next;
    }

    /** Null permitted fields skip the mask. An empty list clears every text column. */
    private static String masked(PreparedPage page, String token, String value) {
        List<String> permitted = page.permittedFields();
        if (permitted == null) {
            return value;
        }
        return permitted.contains(token) ? value : null;
    }

    private boolean replace(PreparedPage page, long articleKey, String field, String current, String incoming,
                            Instant now) {
        if (Objects.equals(current, incoming)) {
            return false;
        }
        if (Objects.equals(ContentHash.sha256(current), ContentHash.sha256(incoming))) {
            return false;
        }
        audit.write("ingest.fact_article", articleKey, "UPDATE", field, incoming, now,
                page.runKey(), page.sourceCode());
        return true;
    }

    private void touchBridge(long bridgeKey, long articleKey, PreparedPage page, Instant now, boolean hashes) {
        FactRow stored = loadFact(articleKey);
        if (hashes) {
            jdbc.update("""
                    UPDATE ingest.bridge_article_source
                    SET last_seen = ?,
                        headline_hash = ?,
                        excerpt_hash = ?,
                        image_url_hash = ?,
                        byline_hash = ?,
                        body_hash = ?,
                        updated_at = ?,
                        updated_by = 'ingest',
                        run_key = ?,
                        record_version = record_version + 1
                    WHERE bridge_key = ?
                    """,
                    SqlTime.ts(now),
                    ContentHash.sha256(stored.headline()),
                    ContentHash.sha256(stored.excerpt()),
                    ContentHash.sha256(stored.imageUrl()),
                    ContentHash.sha256(stored.byline()),
                    ContentHash.sha256(stored.body()),
                    SqlTime.ts(now), page.runKey(), bridgeKey);
        } else {
            jdbc.update("""
                    UPDATE ingest.bridge_article_source
                    SET last_seen = ?,
                        headline_hash = ?,
                        excerpt_hash = ?,
                        image_url_hash = ?,
                        byline_hash = ?,
                        body_hash = ?,
                        updated_at = ?,
                        updated_by = 'ingest',
                        record_version = record_version + 1
                    WHERE bridge_key = ?
                    """,
                    SqlTime.ts(now),
                    ContentHash.sha256(stored.headline()),
                    ContentHash.sha256(stored.excerpt()),
                    ContentHash.sha256(stored.imageUrl()),
                    ContentHash.sha256(stored.byline()),
                    ContentHash.sha256(stored.body()),
                    SqlTime.ts(now), bridgeKey);
        }
    }

    private void mergeBridge(PreparedPage page, PreparedItem item, long articleKey, Instant now) {
        FactRow stored = loadFact(articleKey);
        jdbc.update("""
                MERGE INTO ingest.bridge_article_source (
                    source_code, dedup_key, article_key, permission_key, first_seen, last_seen,
                    headline_hash, excerpt_hash, image_url_hash, byline_hash, body_hash,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                KEY (source_code, dedup_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ingest', 'ingest', ?, 1)
                """,
                page.sourceCode(), item.dedupKey(), articleKey, page.permissionKey(),
                SqlTime.ts(now), SqlTime.ts(now),
                ContentHash.sha256(stored.headline()),
                ContentHash.sha256(stored.excerpt()),
                ContentHash.sha256(stored.imageUrl()),
                ContentHash.sha256(stored.byline()),
                ContentHash.sha256(stored.body()),
                SqlTime.ts(now), SqlTime.ts(now), page.runKey());
    }

    private long insertDimension(PreparedPage page, String canonical, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_article (
                        publisher_code, canonical_url, inserted_at, updated_at,
                        inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, ?, ?, 'ingest', 'ingest', ?, 1)
                    """, new String[]{"article_key"});
            ps.setString(1, page.publisherCode());
            ps.setString(2, canonical);
            ps.setObject(3, SqlTime.ts(now).getValue());
            ps.setObject(4, SqlTime.ts(now).getValue());
            ps.setObject(5, page.runKey());
            return ps;
        }, keys);
        return generated(keys);
    }

    private void insertFact(PreparedPage page, PreparedItem item, long articleKey, Instant now) {
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, permission_key, headline, excerpt, image_url, byline, body,
                    content_updated_at, published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ingest', 'ingest', ?, 1)
                """,
                articleKey, page.publisherCode(), page.permissionKey(),
                masked(page, "headline", item.headline()),
                masked(page, "excerpt", item.excerpt()),
                masked(page, "image_url", item.imageUrl()),
                masked(page, "byline", item.byline()),
                masked(page, "body", item.body()),
                SqlTime.ts(item.contentUpdatedAt()), SqlTime.ts(item.publishedAt()), dateKey(item.publishedAt()),
                SqlTime.ts(now), SqlTime.ts(now), page.runKey());
    }

    private void auditInserts(PreparedPage page, PreparedItem item, long articleKey, Instant now) {
        auditColumn(page, articleKey, "headline", masked(page, "headline", item.headline()), now);
        auditColumn(page, articleKey, "excerpt", masked(page, "excerpt", item.excerpt()), now);
        auditColumn(page, articleKey, "image_url", masked(page, "image_url", item.imageUrl()), now);
        auditColumn(page, articleKey, "byline", masked(page, "byline", item.byline()), now);
        auditColumn(page, articleKey, "body", masked(page, "body", item.body()), now);
    }

    private void auditColumn(PreparedPage page, long articleKey, String field, String value, Instant now) {
        if (value == null) {
            return;
        }
        audit.write("ingest.fact_article", articleKey, "INSERT", field, value, now,
                page.runKey(), page.sourceCode());
    }

    private void reject(PreparedPage page, PreparedItem item, Instant now) {
        observe(page, item.dedupKey(), "REJECT", item.rejectCode(), null, now);
        audit.write("ingest.fact_article_observation", null, "REJECT", "error_code",
                item.rejectCode(), now, page.runKey(), page.sourceCode());
    }

    private void observe(PreparedPage page, String dedupKey, String outcome, String error, Long articleKey,
                         Instant now) {
        jdbc.update("""
                INSERT INTO ingest.fact_article_observation (
                    run_key, dedup_key, outcome, error_code, article_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'ingest', 'ingest', 1)
                """,
                page.runKey(), dedupKey, outcome, error, articleKey, SqlTime.ts(now), SqlTime.ts(now));
    }

    private void writeCheckpoint(PreparedPage page, Instant now) {
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.ops_source_checkpoint WHERE source_code = ?",
                Integer.class, page.sourceCode());
        int rows;
        if (existing == null || existing == 0) {
            rows = jdbc.update("""
                    INSERT INTO ingest.ops_source_checkpoint (
                        source_code, etag, last_modified, archive_url, fence_generation, run_key,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    SELECT source_code, ?, ?, ?, lease_generation, run_key, ?, ?, 'ingest', 'ingest', 1
                    FROM ingest.ops_source_lease
                    WHERE source_code = ? AND lease_generation = ? AND holder = ?
                    """,
                    page.etag(), page.lastModified(), page.archiveUrl(),
                    SqlTime.ts(now), SqlTime.ts(now),
                    page.sourceCode(), page.fenceGeneration(), page.holder());
        } else {
            rows = jdbc.update("""
                    UPDATE ingest.ops_source_checkpoint
                    SET etag = ?,
                        last_modified = ?,
                        archive_url = ?,
                        updated_at = ?,
                        updated_by = 'ingest',
                        record_version = record_version + 1
                    WHERE source_code = ? AND fence_generation = ?
                    """,
                    page.etag(), page.lastModified(), page.archiveUrl(),
                    SqlTime.ts(now), page.sourceCode(), page.fenceGeneration());
        }
        if (rows != 1) {
            throw new StaleFenceException("checkpoint rejected for " + page.sourceCode());
        }
    }

    private Set<String> domains(String publisherCode) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT domain FROM ingest.dim_publisher_domain WHERE publisher_code = ?",
                String.class, publisherCode));
    }

    private static String canonical(String url, Set<String> domains) {
        String normalized = CanonicalUrls.normalize(url);
        if (normalized == null) {
            return null;
        }
        for (String domain : domains) {
            if (DomainUtil.matchesPublisherDomain(normalized, domain)) {
                return normalized;
            }
        }
        return null;
    }

    private BridgeRow findBridge(String sourceCode, String dedupKey) {
        var rows = jdbc.query("""
                SELECT bridge_key, article_key, permission_key
                FROM ingest.bridge_article_source
                WHERE source_code = ? AND dedup_key = ?
                """,
                (rs, n) -> new BridgeRow(rs.getLong("bridge_key"), rs.getLong("article_key"),
                        rs.getObject("permission_key", Long.class)),
                sourceCode, dedupKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Long findArticle(String publisherCode, String canonical) {
        var rows = jdbc.queryForList("""
                SELECT article_key FROM ingest.dim_article
                WHERE publisher_code = ? AND canonical_url = ?
                """, Long.class, publisherCode, canonical);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private FactRow loadFact(long articleKey) {
        return jdbc.queryForObject("""
                SELECT headline, excerpt, image_url, byline, body, content_updated_at
                FROM ingest.fact_article WHERE article_key = ?
                """,
                (rs, n) -> new FactRow(
                        rs.getString("headline"),
                        rs.getString("excerpt"),
                        rs.getString("image_url"),
                        rs.getString("byline"),
                        rs.getString("body"),
                        readInstant(rs.getObject("content_updated_at", OffsetDateTime.class))),
                articleKey);
    }

    private int count(long runKey, String outcome) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article_observation
                WHERE run_key = ? AND outcome = ?
                """, Integer.class, runKey, outcome);
        return count == null ? 0 : count;
    }

    private static Integer dateKey(Instant published) {
        if (published == null || !DateKeys.inCatalog(published)) {
            return null;
        }
        return DateKeys.toKey(published);
    }

    private static Instant readInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static long generated(KeyHolder keys) {
        Number key = keys.getKey();
        if (key == null) {
            throw new IllegalStateException("database did not return an identity");
        }
        return key.longValue();
    }

    private record BridgeRow(long bridgeKey, long articleKey, Long permissionKey) {
    }

    private record FactRow(String headline, String excerpt, String imageUrl, String byline, String body,
                           Instant contentUpdatedAt) {
    }
}
