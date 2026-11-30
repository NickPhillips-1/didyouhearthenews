package com.newsrater.lean;

import com.newsrater.ingest.ContentHash;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;

/** JDBC writes for schema {@code lean}. This class never inserts or updates {@code PUBLIC.dim_outlet}. */
final class LeanDb {

    static final String ACTOR = "lean-cli";

    private static final Set<String> RATED = Set.of(
            "LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT");

    private LeanDb() {
    }

    static void requireVersion3(Connection conn) throws SQLException {
        String history = flywayHistoryTable(conn);
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM " + history
                        + " WHERE " + column(conn, "VERSION") + " = '3' AND " + column(conn, "SUCCESS") + " = TRUE");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getInt(1) == 0) {
                throw new LeanException(2, "start the backend once so V3 can apply");
            }
        }
    }

    /**
     * Flyway quotes {@code flyway_schema_history} in lowercase. H2 folds an unquoted name
     * to upper case, so the history table has to be addressed by the name it was stored under.
     */
    private static String flywayHistoryTable(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT TABLE_SCHEMA, TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
                WHERE UPPER(TABLE_NAME) = 'FLYWAY_SCHEMA_HISTORY'
                """);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new LeanException(2, "start the backend once so V3 can apply");
            }
            return quote(rs.getString(1)) + "." + quote(rs.getString(2));
        }
    }

    private static String column(Connection conn, String upperName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                WHERE UPPER(TABLE_NAME) = 'FLYWAY_SCHEMA_HISTORY' AND UPPER(COLUMN_NAME) = ?
                """)) {
            ps.setString(1, upperName);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new LeanException(2, "start the backend once so V3 can apply");
                }
                return quote(rs.getString(1));
            }
        }
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    /** Stable opaque id. Hex of domain, window start, and window end. The text is not the domain. */
    static String sampleCode(String domain, LocalDate from, LocalDate to) {
        return ContentHash.sha256(domain + "|" + from + "|" + to);
    }

    static boolean alreadyInSeedCatalog(Connection conn, String domain) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT bias FROM dim_outlet WHERE domain = ?")) {
            ps.setString(1, domain);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                String bias = rs.getString(1);
                return bias != null && RATED.contains(bias);
            }
        }
    }

    static Long findSample(Connection conn, String domain, LocalDate from, LocalDate to) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT sample_key FROM lean.sample
                WHERE domain = ? AND window_start = ? AND window_end = ?
                """)) {
            ps.setString(1, domain);
            ps.setObject(2, from);
            ps.setObject(3, to);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rs.getLong(1);
            }
        }
    }

    static long findSampleByCode(Connection conn, String sampleCode) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT sample_key FROM lean.sample WHERE sample_code = ?")) {
            ps.setString(1, sampleCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new LeanException(1, "unknown sampleCode");
                }
                return rs.getLong(1);
            }
        }
    }

    static long ensureSample(Connection conn, String domain, LocalDate from, LocalDate to) throws SQLException {
        Long existing = findSample(conn, domain, from, to);
        if (existing != null) {
            return existing;
        }
        boolean seed = alreadyInSeedCatalog(conn, domain);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lean.sample (
                    sample_code, domain, publisher_code, window_start, window_end,
                    headline_count, distinct_date_count, eligible, gate_reason,
                    selection_assessed, already_in_seed_catalog, largest_event_share,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, NULL, ?, ?, 0, 0, FALSE, 'empty', FALSE, ?, NULL, ?, ?, ?, ?, 1)
                """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, sampleCode(domain, from, to));
            ps.setString(2, domain);
            ps.setObject(3, from);
            ps.setObject(4, to);
            ps.setBoolean(5, seed);
            ps.setObject(6, now);
            ps.setObject(7, now);
            ps.setString(8, ACTOR);
            ps.setString(9, ACTOR);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("sample insert did not return a key");
                }
                return keys.getLong(1);
            }
        }
    }

    static long upsertExportedSample(Connection conn, ExportedSample sample) throws SQLException {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Long existing = findSample(conn, sample.domain, sample.windowStart, sample.windowEnd);
        if (existing == null) {
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO lean.sample (
                        sample_code, domain, publisher_code, window_start, window_end,
                        headline_count, distinct_date_count, eligible, gate_reason,
                        selection_assessed, already_in_seed_catalog, largest_event_share,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, ?, NULL, ?, ?, ?, ?, 1)
                    """, Statement.RETURN_GENERATED_KEYS)) {
                bindSample(ps, sample, now);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("sample insert did not return a key");
                    }
                    long key = keys.getLong(1);
                    replaceArticles(conn, key, sample, now);
                    return key;
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE lean.sample
                SET publisher_code = ?,
                    headline_count = ?,
                    distinct_date_count = ?,
                    eligible = ?,
                    gate_reason = ?,
                    selection_assessed = FALSE,
                    already_in_seed_catalog = ?,
                    largest_event_share = NULL,
                    updated_at = ?,
                    updated_by = ?,
                    record_version = record_version + 1
                WHERE sample_key = ?
                """)) {
            ps.setString(1, sample.publisherCode);
            ps.setInt(2, sample.headlineCount);
            ps.setInt(3, sample.distinctDateCount);
            ps.setBoolean(4, sample.eligible);
            if (sample.gateReason == null) {
                ps.setNull(5, Types.VARCHAR);
            } else {
                ps.setString(5, sample.gateReason);
            }
            ps.setBoolean(6, sample.alreadyInSeedCatalog);
            ps.setObject(7, now);
            ps.setString(8, ACTOR);
            ps.setLong(9, existing);
            ps.executeUpdate();
        }
        replaceArticles(conn, existing, sample, now);
        return existing;
    }

    private static void bindSample(PreparedStatement ps, ExportedSample sample, OffsetDateTime now)
            throws SQLException {
        ps.setString(1, sample.sampleCode);
        ps.setString(2, sample.domain);
        ps.setString(3, sample.publisherCode);
        ps.setObject(4, sample.windowStart);
        ps.setObject(5, sample.windowEnd);
        ps.setInt(6, sample.headlineCount);
        ps.setInt(7, sample.distinctDateCount);
        ps.setBoolean(8, sample.eligible);
        if (sample.gateReason == null) {
            ps.setNull(9, Types.VARCHAR);
        } else {
            ps.setString(9, sample.gateReason);
        }
        ps.setBoolean(10, sample.alreadyInSeedCatalog);
        ps.setObject(11, now);
        ps.setObject(12, now);
        ps.setString(13, ACTOR);
        ps.setString(14, ACTOR);
    }

    private static void replaceArticles(Connection conn, long sampleKey, ExportedSample sample, OffsetDateTime now)
            throws SQLException {
        try (PreparedStatement delete = conn.prepareStatement(
                "DELETE FROM lean.sample_article WHERE sample_key = ?")) {
            delete.setLong(1, sampleKey);
            delete.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lean.sample_article (
                    sample_key, article_key, headline, headline_hash, publisher_code, source_codes,
                    published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
                """)) {
            for (SnapshotArticle article : sample.articles) {
                ps.setLong(1, sampleKey);
                ps.setLong(2, article.articleKey);
                ps.setString(3, article.headline);
                ps.setString(4, article.headlineHash);
                ps.setString(5, article.publisherCode);
                ps.setString(6, article.sourceCodes);
                if (article.publishedAt == null) {
                    ps.setNull(7, Types.TIMESTAMP_WITH_TIMEZONE);
                } else {
                    ps.setObject(7, article.publishedAt);
                }
                ps.setInt(8, article.publishedDateKey);
                ps.setObject(9, now);
                ps.setObject(10, now);
                ps.setString(11, ACTOR);
                ps.setString(12, ACTOR);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    static void upsertProposal(Connection conn, long sampleKey, ProposalRow row) throws SQLException {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String status = null;
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT status FROM lean.proposal
                WHERE sample_key = ? AND model_version = ?
                """)) {
            ps.setLong(1, sampleKey);
            ps.setString(2, row.modelVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    status = rs.getString(1);
                }
            }
        }
        if ("APPROVED".equals(status)) {
            return;
        }
        if (status == null) {
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO lean.proposal (
                        sample_key, model_version, proposed_bias, side, abstain, confidence, threshold,
                        evidence, why_text, would_change_my_mind, already_in_seed_catalog,
                        not_a_measurement, status,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?, ?, 1)
                    """)) {
                bindProposal(ps, sampleKey, row, now, true);
                ps.executeUpdate();
            }
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE lean.proposal
                SET proposed_bias = ?,
                    side = ?,
                    abstain = ?,
                    confidence = ?,
                    threshold = ?,
                    evidence = ?,
                    why_text = ?,
                    would_change_my_mind = ?,
                    already_in_seed_catalog = ?,
                    not_a_measurement = TRUE,
                    status = ?,
                    updated_at = ?,
                    updated_by = ?,
                    record_version = record_version + 1
                WHERE sample_key = ? AND model_version = ? AND status <> 'APPROVED'
                """)) {
            int index = bindProposalValues(ps, row, 1);
            ps.setObject(index++, now);
            ps.setString(index++, ACTOR);
            ps.setLong(index++, sampleKey);
            ps.setString(index, row.modelVersion);
            int updated = ps.executeUpdate();
            if (updated != 1) {
                throw new LeanException(1, "approved proposal was left unchanged");
            }
        }
    }

    private static void bindProposal(PreparedStatement ps, long sampleKey, ProposalRow row, OffsetDateTime now,
                                     boolean insert) throws SQLException {
        int index = 1;
        if (insert) {
            ps.setLong(index++, sampleKey);
            ps.setString(index++, row.modelVersion);
        }
        index = bindProposalValues(ps, row, index);
        ps.setObject(index++, now);
        ps.setObject(index++, now);
        ps.setString(index++, ACTOR);
        ps.setString(index, ACTOR);
    }

    private static int bindProposalValues(PreparedStatement ps, ProposalRow row, int index) throws SQLException {
        if (row.proposedBias == null) {
            ps.setNull(index++, Types.VARCHAR);
        } else {
            ps.setString(index++, row.proposedBias);
        }
        if (row.side == null) {
            ps.setNull(index++, Types.VARCHAR);
        } else {
            ps.setString(index++, row.side);
        }
        ps.setBoolean(index++, row.abstain);
        ps.setBigDecimal(index++, row.confidence);
        if (row.threshold == null) {
            ps.setNull(index++, Types.NUMERIC);
        } else {
            ps.setBigDecimal(index++, row.threshold);
        }
        ps.setString(index++, row.evidence);
        if (row.why == null) {
            ps.setNull(index++, Types.CLOB);
        } else {
            ps.setString(index++, row.why);
        }
        if (row.wouldChangeMyMind == null) {
            ps.setNull(index++, Types.CLOB);
        } else {
            ps.setString(index++, row.wouldChangeMyMind);
        }
        ps.setBoolean(index++, row.alreadyInSeedCatalog);
        ps.setString(index++, row.status);
        return index;
    }

    static StoredProposal findProposal(Connection conn, String domain, LocalDate from, LocalDate to,
                                       String modelVersion) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT p.proposal_key, p.sample_key, p.status, p.abstain, p.evidence
                FROM lean.proposal p
                JOIN lean.sample s ON s.sample_key = p.sample_key
                WHERE s.domain = ? AND s.window_start = ? AND s.window_end = ? AND p.model_version = ?
                """)) {
            ps.setString(1, domain);
            ps.setObject(2, from);
            ps.setObject(3, to);
            ps.setString(4, modelVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new StoredProposal(
                        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBoolean(4), rs.getString(5));
            }
        }
    }

    static void approve(Connection conn, long proposalKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                UPDATE lean.proposal
                SET status = 'APPROVED',
                    updated_at = ?,
                    updated_by = ?,
                    record_version = record_version + 1
                WHERE proposal_key = ? AND status = 'PENDING'
                """)) {
            ps.setObject(1, OffsetDateTime.now(ZoneOffset.UTC));
            ps.setString(2, ACTOR);
            ps.setLong(3, proposalKey);
            if (ps.executeUpdate() != 1) {
                throw new LeanException(1, "proposal is not pending");
            }
        }
    }

    record ExportedSample(
            String sampleCode,
            String domain,
            String publisherCode,
            LocalDate windowStart,
            LocalDate windowEnd,
            int headlineCount,
            int distinctDateCount,
            boolean eligible,
            String gateReason,
            boolean alreadyInSeedCatalog,
            List<SnapshotArticle> articles) {
    }

    record SnapshotArticle(
            long articleKey,
            String headline,
            String headlineHash,
            String publisherCode,
            String sourceCodes,
            OffsetDateTime publishedAt,
            int publishedDateKey) {
    }

    record ProposalRow(
            String modelVersion,
            String proposedBias,
            String side,
            boolean abstain,
            BigDecimal confidence,
            BigDecimal threshold,
            String evidence,
            String why,
            String wouldChangeMyMind,
            boolean alreadyInSeedCatalog,
            String status) {
    }

    record StoredProposal(long proposalKey, long sampleKey, String status, boolean abstain, String evidence) {
    }
}
