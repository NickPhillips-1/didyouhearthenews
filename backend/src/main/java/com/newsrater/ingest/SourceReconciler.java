package com.newsrater.ingest;

import com.newsrater.ingest.IngestSettings.SourceSpec;
import com.newsrater.service.DomainUtil;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Startup SCD2 for publisher, source, and permission. Each source is its own transaction.
 * A stricter permission runs purge in that same transaction.
 */
@Component
public class SourceReconciler {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final IngestSettings settings;
    private final IngestPurge purge;
    private final IngestAudit audit;

    public SourceReconciler(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                            IngestSettings settings, IngestPurge purge) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.settings = settings;
        this.purge = purge;
        this.audit = new IngestAudit(jdbc);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void onReady() {
        reconcile();
    }

    public void reconcile() {
        for (SourceSpec spec : settings.getSources()) {
            tx.executeWithoutResult(status -> reconcileOne(spec));
        }
        disableRetiredSources();
    }

    /** A catalog that no longer lists a source stops collecting from it. */
    private void disableRetiredSources() {
        if (settings.getSources().isEmpty()) {
            return;
        }
        Set<String> live = new HashSet<>();
        for (SourceSpec spec : settings.getSources()) {
            if (spec.getCode() != null && !spec.getCode().isBlank()) {
                live.add(spec.getCode());
            }
        }
        List<String> current = jdbc.queryForList("""
                SELECT source_code FROM ingest.dim_source
                WHERE is_current = TRUE AND enabled = TRUE
                """, String.class);
        Instant now = Instant.now();
        for (String code : current) {
            if (live.contains(code)) {
                continue;
            }
            jdbc.update("""
                    UPDATE ingest.dim_source
                    SET enabled = FALSE, updated_at = ?, updated_by = 'ingest',
                        record_version = record_version + 1
                    WHERE source_code = ? AND is_current = TRUE
                    """, SqlTime.ts(now), code);
        }
    }

    private void reconcileOne(SourceSpec spec) {
        if (spec.getCode() == null || spec.getCode().isBlank()
                || spec.getPublisherCode() == null || spec.getPublisherName() == null) {
            throw new IllegalStateException("ingest source needs code, publisher-code, and publisher-name");
        }
        Instant now = Instant.now();
        ensurePublisher(spec, now);
        ensureDefaultPermission(now);
        ensureSource(spec, now);
        ensureOverride(spec, now);
        if (spec.isApproved()) {
            ensureLease(spec.getCode(), now);
        }
    }

    private void ensurePublisher(SourceSpec spec, Instant now) {
        Set<String> wanted = new HashSet<>();
        for (String domain : spec.getDomains()) {
            wanted.add(publisherDomain(domain));
        }
        List<PublisherRow> rows = jdbc.query("""
                SELECT publisher_key, name FROM ingest.dim_publisher
                WHERE publisher_code = ? AND is_current = TRUE
                """,
                (rs, n) -> new PublisherRow(rs.getLong("publisher_key"), rs.getString("name")),
                spec.getPublisherCode());
        Set<String> have = new HashSet<>(jdbc.queryForList(
                "SELECT domain FROM ingest.dim_publisher_domain WHERE publisher_code = ?",
                String.class, spec.getPublisherCode()));
        if (rows.isEmpty()) {
            long key = insertPublisher(spec, now);
            audit.write("ingest.dim_publisher", key, "SCD_OPEN", "publisher_code",
                    spec.getPublisherCode(), now, null, spec.getCode());
            replaceDomains(spec.getPublisherCode(), wanted, now);
            return;
        }
        PublisherRow current = rows.get(0);
        if (current.name().equals(spec.getPublisherName()) && have.equals(wanted)) {
            return;
        }
        closePublisher(current.key(), now);
        audit.write("ingest.dim_publisher", current.key(), "SCD_CLOSE", "publisher_code",
                spec.getPublisherCode(), now, null, spec.getCode());
        long key = insertPublisher(spec, now);
        audit.write("ingest.dim_publisher", key, "SCD_OPEN", "publisher_code",
                spec.getPublisherCode(), now, null, spec.getCode());
        replaceDomains(spec.getPublisherCode(), wanted, now);
    }

    private long insertPublisher(SourceSpec spec, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_publisher (
                        publisher_code, name, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, TRUE, ?, ?, ?, 'ingest', 'ingest', NULL, 1)
                    """, new String[]{"publisher_key"});
            ps.setString(1, spec.getPublisherCode());
            ps.setString(2, spec.getPublisherName());
            ps.setObject(3, SqlTime.ts(now).getValue());
            ps.setObject(4, SqlTime.ts(now).getValue());
            ps.setObject(5, SqlTime.ts(now).getValue());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private void closePublisher(long key, Instant now) {
        jdbc.update("""
                UPDATE ingest.dim_publisher
                SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE publisher_key = ?
                """, SqlTime.ts(now), SqlTime.ts(now), key);
    }

    private void replaceDomains(String publisherCode, Set<String> domains, Instant now) {
        jdbc.update("DELETE FROM ingest.dim_publisher_domain WHERE publisher_code = ?", publisherCode);
        for (String domain : domains) {
            jdbc.update("""
                    INSERT INTO ingest.dim_publisher_domain (
                        publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by,
                        run_key, record_version)
                    VALUES (?, ?, ?, ?, 'ingest', 'ingest', NULL, 1)
                    """, publisherCode, domain, SqlTime.ts(now), SqlTime.ts(now));
        }
    }

    private void ensureDefaultPermission(Instant now) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.dim_permission
                WHERE is_current = TRUE AND publisher_code IS NULL
                """, Integer.class);
        if (count != null && count > 0) {
            return;
        }
        long key = insertPermission(null, null, now);
        audit.write("ingest.dim_permission", key, "SCD_OPEN", "permission", "DEFAULT", now, null, null);
    }

    private void ensureSource(SourceSpec spec, Instant now) {
        String kind = spec.getKind() == null ? "RSS" : spec.getKind().trim().toUpperCase(Locale.ROOT);
        List<SourceRow> rows = jdbc.query("""
                SELECT source_key, endpoint, kind, approved, enabled, credential_env, paused_by_admin
                FROM ingest.dim_source
                WHERE source_code = ? AND is_current = TRUE
                """,
                (rs, n) -> new SourceRow(
                        rs.getLong("source_key"),
                        rs.getString("endpoint"),
                        rs.getString("kind"),
                        rs.getBoolean("approved"),
                        rs.getBoolean("enabled"),
                        rs.getString("credential_env"),
                        rs.getBoolean("paused_by_admin")),
                spec.getCode());
        if (rows.isEmpty()) {
            long key = insertSource(spec, kind, spec.isApproved(), spec.isApproved(), now);
            audit.write("ingest.dim_source", key, "SCD_OPEN", "source_code", spec.getCode(),
                    now, null, spec.getCode());
            return;
        }
        SourceRow current = rows.get(0);
        boolean paused = current.paused();
        boolean approved = current.approved() || spec.isApproved();
        boolean enabled = paused ? false : current.enabled() || spec.isApproved();
        boolean endpointChanged = !Objects.equals(current.endpoint(), spec.getEndpoint());
        if (!endpointChanged
                && Objects.equals(current.kind(), kind)
                && current.approved() == approved
                && current.enabled() == enabled
                && Objects.equals(current.credentialEnv(), spec.getCredentialEnv())) {
            if (approved) {
                ensureLease(spec.getCode(), now);
            }
            return;
        }
        jdbc.update("""
                UPDATE ingest.dim_source
                SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE source_key = ?
                """, SqlTime.ts(now), SqlTime.ts(now), current.key());
        audit.write("ingest.dim_source", current.key(), "SCD_CLOSE", "source_code", spec.getCode(),
                now, null, spec.getCode());
        long key = insertSource(spec, kind, approved, enabled, now);
        if (paused) {
            jdbc.update("UPDATE ingest.dim_source SET paused_by_admin = TRUE, enabled = FALSE WHERE source_key = ?", key);
        }
        audit.write("ingest.dim_source", key, "SCD_OPEN", "source_code", spec.getCode(),
                now, null, spec.getCode());
        if (endpointChanged) {
            clearCheckpointValidators(spec.getCode(), now);
        }
    }

    /** Old feed validators would 304 the new endpoint and store nothing. */
    private void clearCheckpointValidators(String sourceCode, Instant now) {
        jdbc.update("""
                UPDATE ingest.ops_source_checkpoint
                SET etag = NULL,
                    last_modified = NULL,
                    archive_url = NULL,
                    updated_at = ?,
                    updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE source_code = ?
                """, SqlTime.ts(now), sourceCode);
    }

    private long insertSource(SourceSpec spec, String kind, boolean approved, boolean enabled, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_source (
                        source_code, publisher_code, kind, endpoint, credential_env,
                        approved, reviewed_at, enabled, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, 'ingest', 'ingest', NULL, 1)
                    """, new String[]{"source_key"});
            ps.setString(1, spec.getCode());
            ps.setString(2, spec.getPublisherCode());
            ps.setString(3, kind);
            ps.setString(4, spec.getEndpoint());
            ps.setString(5, spec.getCredentialEnv());
            ps.setBoolean(6, approved);
            if (approved) {
                ps.setObject(7, SqlTime.ts(now).getValue());
            } else {
                ps.setObject(7, null);
            }
            ps.setBoolean(8, enabled);
            ps.setObject(9, SqlTime.ts(now).getValue());
            ps.setObject(10, SqlTime.ts(now).getValue());
            ps.setObject(11, SqlTime.ts(now).getValue());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private void ensureOverride(SourceSpec spec, Instant now) {
        List<PermissionRow> rows = jdbc.query("""
                SELECT permission_key, expires_at FROM ingest.dim_permission
                WHERE publisher_code = ? AND is_current = TRUE
                """,
                (rs, n) -> new PermissionRow(
                        rs.getLong("permission_key"),
                        readInstant(rs.getObject("expires_at", OffsetDateTime.class))),
                spec.getPublisherCode());
        Instant grant = spec.getGrantExpiresAt();
        if (rows.isEmpty()) {
            if (grant == null) {
                return;
            }
            long key = insertPermission(spec.getPublisherCode(), grant, now);
            audit.write("ingest.dim_permission", key, "SCD_OPEN", "permission",
                    spec.getPublisherCode(), now, null, spec.getCode());
            return;
        }
        PermissionRow current = rows.get(0);
        if (Objects.equals(current.expiresAt(), grant)) {
            return;
        }
        boolean stricter = grant == null || current.expiresAt() == null || grant.isBefore(current.expiresAt());
        jdbc.update("""
                UPDATE ingest.dim_permission
                SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE permission_key = ?
                """, SqlTime.ts(now), SqlTime.ts(now), current.key());
        audit.write("ingest.dim_permission", current.key(), "SCD_CLOSE", "permission",
                spec.getPublisherCode(), now, null, spec.getCode());
        if (grant != null) {
            long key = insertPermission(spec.getPublisherCode(), grant, now);
            audit.write("ingest.dim_permission", key, "SCD_OPEN", "permission",
                    spec.getPublisherCode(), now, null, spec.getCode());
        }
        if (stricter) {
            purge.purgePermission(current.key());
        }
    }

    private long insertPermission(String publisherCode, Instant expiresAt, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_permission (
                        publisher_code, expires_at, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, TRUE, ?, ?, ?, 'ingest', 'ingest', NULL, 1)
                    """, new String[]{"permission_key"});
            ps.setString(1, publisherCode);
            if (expiresAt == null) {
                ps.setObject(2, null);
            } else {
                ps.setObject(2, SqlTime.ts(expiresAt).getValue());
            }
            ps.setObject(3, SqlTime.ts(now).getValue());
            ps.setObject(4, SqlTime.ts(now).getValue());
            ps.setObject(5, SqlTime.ts(now).getValue());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private void ensureLease(String sourceCode, Instant now) {
        jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                SELECT ?, NULL, NULL, 0, ?, ?, 'ingest', 'ingest', NULL, 1
                WHERE NOT EXISTS (
                    SELECT 1 FROM ingest.ops_source_lease WHERE source_code = ?
                )
                """, sourceCode, SqlTime.ts(now), SqlTime.ts(now), sourceCode);
    }

    /** Lowercase host with www stripped. {@code abcnews.go.com} is not shortened to {@code go.com}. */
    private static String publisherDomain(String domain) {
        String host = DomainUtil.publisherHost(domain);
        return host == null ? domain.trim().toLowerCase(Locale.ROOT) : host;
    }

    private static Instant readInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private record PublisherRow(long key, String name) {
    }

    private record SourceRow(
            long key, String endpoint, String kind, boolean approved, boolean enabled, String credentialEnv, boolean paused) {
    }

    private record PermissionRow(long key, Instant expiresAt) {
    }
}
