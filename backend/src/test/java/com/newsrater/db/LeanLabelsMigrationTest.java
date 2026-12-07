package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.IngestTestBox;
import java.util.TreeSet;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class LeanLabelsMigrationTest {

    @Test
    void leanTablesExistAndTheOutletStarIsUnchanged() {
        DataSource ds = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(ds);
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        assertThat(tables(jdbc, "LEAN")).containsExactlyInAnyOrder(
                "ADJUDICATION", "PROPOSAL", "REVIEW", "SAMPLE", "SAMPLE_ARTICLE");
        assertThat(tables(jdbc, "PUBLIC")).containsExactlyInAnyOrder(
                "DIM_DATE", "DIM_OUTLET", "DIM_STORY", "FACT_ARTICLE",
                "READER_ACCOUNT", "READER_INTEREST", "flyway_schema_history");
        assertThat(columns(jdbc, "DIM_OUTLET")).containsExactlyInAnyOrder(
                "BIAS", "DOMAIN", "FACTUALITY", "NAME", "OUTLET_KEY", "OWNERSHIP", "RSS_URL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dim_outlet", Integer.class)).isZero();
    }

    @Test
    void abstainAndMeasurementChecksRejectBadRowsAndUniquesHold() {
        DataSource ds = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(ds);
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.update("""
                INSERT INTO lean.sample (
                    sample_code, domain, window_start, window_end,
                    headline_count, distinct_date_count, eligible, selection_assessed,
                    already_in_seed_catalog,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (
                    'code-1', 'example.test', DATE '2026-11-09', DATE '2026-11-28',
                    0, 0, FALSE, FALSE, FALSE,
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """);
        Long sampleKey = jdbc.queryForObject(
                "SELECT sample_key FROM lean.sample WHERE domain = 'example.test'", Long.class);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence, evidence,
                    already_in_seed_catalog, not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'bad-flag', 'CENTER', 'CENTER', FALSE, 0.5, '[]',
                    FALSE, FALSE, 'PENDING',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey)).hasMessageContaining("CK_PROPOSAL_NOT_A_MEASUREMENT");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence, evidence,
                    already_in_seed_catalog, not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'bad-abstain', 'LEFT', 'LEFT', TRUE, 0.0, '[]',
                    FALSE, TRUE, 'ABSTAINED',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey)).hasMessageContaining("CK_PROPOSAL_ABSTAIN");

        jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence, evidence,
                    already_in_seed_catalog, not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'abstain-1', NULL, NULL, TRUE, 0.0, '[]',
                    FALSE, TRUE, 'ABSTAINED',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey);
        assertThat(jdbc.queryForObject("""
                SELECT confidence FROM lean.proposal WHERE model_version = 'abstain-1'
                """, java.math.BigDecimal.class)).isEqualByComparingTo("0.0");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, abstain, confidence, evidence,
                    already_in_seed_catalog, not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'abstain-1', TRUE, 0.0, '[]',
                    FALSE, TRUE, 'ABSTAINED',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey)).isInstanceOf(org.springframework.dao.DataAccessException.class);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO lean.sample (
                    sample_code, domain, window_start, window_end,
                    headline_count, distinct_date_count, eligible, selection_assessed,
                    already_in_seed_catalog,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (
                    'code-2', 'example.test', DATE '2026-11-09', DATE '2026-11-28',
                    0, 0, FALSE, FALSE, FALSE,
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """)).isInstanceOf(org.springframework.dao.DataAccessException.class);

        jdbc.update("""
                INSERT INTO lean.review (
                    sample_key, reviewer_id, label, support_article_keys,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'ada', 'INCONCLUSIVE', '[]',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO lean.review (
                    sample_key, reviewer_id, label, support_article_keys,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'ada', 'CENTER', '[]',
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey)).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    private static TreeSet<String> tables(JdbcTemplate jdbc, String schema) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE'
                """, String.class, schema));
    }

    private static TreeSet<String> columns(JdbcTemplate jdbc, String table) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = ?
                """, String.class, table));
    }
}
