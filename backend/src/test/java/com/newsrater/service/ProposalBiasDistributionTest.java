package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.ingest.IngestTestBox;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.repository.LeanProposalRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * An abstain stays off the bar. A non-abstain proposal is counted.
 * Neither path inserts {@code dim_outlet}.
 */
class ProposalBiasDistributionTest {

    @Test
    void abstainStaysOutAndAProposalIsCountedWithoutInsertingAnOutlet() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO dim_outlet (domain, name, bias) VALUES ('reuters.com', 'Reuters', 'CENTER')");
        insertProposal(jdbc, "reuters.com", true, null, null, "ABSTAINED", new BigDecimal("0.0000"));
        insertProposal(jdbc, "quiet.example", true, null, null, "ABSTAINED", new BigDecimal("0.0000"));
        insertProposal(jdbc, "counted.example", false, "LEAN_LEFT", "LEFT", "PENDING", new BigDecimal("0.8000"));
        List<String> outletsBefore = outlets(jdbc);

        Map<String, Bias> proposals = new LeanProposalRepository(jdbc).latestNonAbstain();
        Article approved = new Article("https://www.reuters.com/world", "reuters.com");
        approved.setOutlet(new Outlet("reuters.com", "Reuters", Bias.CENTER));
        Article quiet = new Article("https://quiet.example/a", "quiet.example");
        Article counted = new Article("https://counted.example/a", "counted.example");
        BiasDistributionDto dto = new BiasDistributionService().compute(
                List.of(approved, quiet, counted), proposals);

        assertThat(proposals).containsEntry("counted.example", Bias.LEAN_LEFT);
        assertThat(proposals).doesNotContainKey("quiet.example");
        assertThat(proposals).doesNotContainKey("reuters.com");
        assertThat(dto.left()).isEqualTo(1);
        assertThat(dto.center()).isEqualTo(1);
        assertThat(dto.right()).isZero();
        assertThat(dto.untracked()).isEqualTo(1);
        assertThat(dto.trackedTotal()).isEqualTo(2);
        assertThat(dto.leftPct() + dto.centerPct() + dto.rightPct()).isEqualTo(100);
        assertThat(outlets(jdbc)).isEqualTo(outletsBefore);
        assertThat(jdbc.queryForObject(
                "SELECT CAST(bias AS VARCHAR) FROM dim_outlet WHERE domain = 'reuters.com'", String.class))
                .isEqualTo("CENTER");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dim_outlet WHERE domain IN ('quiet.example', 'counted.example')",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM lean.proposal WHERE not_a_measurement = FALSE", Integer.class)).isZero();
    }

    private static void insertProposal(
            JdbcTemplate jdbc,
            String domain,
            boolean abstain,
            String bias,
            String side,
            String status,
            BigDecimal confidence) {
        jdbc.update("""
                INSERT INTO lean.sample (
                    sample_code, domain, publisher_code, window_start, window_end,
                    headline_count, distinct_date_count, eligible, gate_reason,
                    selection_assessed, already_in_seed_catalog, largest_event_share,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, NULL, DATE '2026-11-09', DATE '2026-11-29',
                        0, 0, FALSE, 'empty', FALSE, FALSE, NULL,
                        CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, "code-" + domain, domain);
        Long sampleKey = jdbc.queryForObject(
                "SELECT sample_key FROM lean.sample WHERE domain = ?", Long.class, domain);
        jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence, threshold,
                    evidence, why_text, would_change_my_mind, already_in_seed_catalog,
                    not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'test-model', ?, ?, ?, ?, NULL, '[]', NULL, NULL, FALSE, TRUE, ?,
                        CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey, bias, side, abstain, confidence, status);
    }

    private static List<String> outlets(JdbcTemplate jdbc) {
        return jdbc.query("""
                SELECT domain || '|' || name || '|' || CAST(bias AS VARCHAR)
                FROM dim_outlet ORDER BY domain
                """, (rs, row) -> rs.getString(1));
    }
}
