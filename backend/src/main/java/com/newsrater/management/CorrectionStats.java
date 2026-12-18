package com.newsrater.management;

import com.newsrater.dto.ManagementRateDto;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * "Stories I corrected": distinct stories that received a grouping correction in the window, over
 * distinct stories that received any administrator review verdict in the window. Undone changes leave
 * both counts. Correction actions are counted separately.
 */
@Component
public class CorrectionStats {

    private final JdbcTemplate jdbc;

    public CorrectionStats(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ManagementRateDto storiesCorrected(Instant from, Instant to) {
        long[] counts = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT CASE WHEN grouping_correction THEN subject_event_key END) AS corrected,
                       COUNT(DISTINCT subject_event_key) AS reviewed
                FROM cluster.fact_correction
                WHERE review_verdict = TRUE
                  AND reversed_at IS NULL
                  AND subject_event_key IS NOT NULL
                  AND occurred_at >= ? AND occurred_at < ?
                """, (rs, row) -> new long[] {rs.getLong("corrected"), rs.getLong("reviewed")},
                Rates.ts(from), Rates.ts(to));
        return counts == null ? Rates.rate(0, 0) : Rates.rate(counts[0], counts[1]);
    }

    /** Grouping correction actions in the window. One combine, split, or move is one action. */
    public long correctionActions(Instant from, Instant to) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT CASE
                           WHEN action_key IS NOT NULL THEN 'change-' || CAST(action_key AS VARCHAR(20))
                           WHEN audit_key IS NOT NULL THEN 'audit-' || CAST(audit_key AS VARCHAR(20))
                           ELSE 'row-' || CAST(correction_key AS VARCHAR(20))
                       END)
                FROM cluster.fact_correction
                WHERE grouping_correction = TRUE
                  AND reversed_at IS NULL
                  AND occurred_at >= ? AND occurred_at < ?
                """, Long.class, Rates.ts(from), Rates.ts(to));
        return count == null ? 0L : count;
    }

    /** Review verdicts in the window, one per answered article or pair. */
    public long reviewVerdicts(Instant from, Instant to) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE review_verdict = TRUE AND reversed_at IS NULL AND occurred_at >= ? AND occurred_at < ?
                """, Long.class, Rates.ts(from), Rates.ts(to));
        return count == null ? 0L : count;
    }
}
