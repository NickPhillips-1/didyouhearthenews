package com.newsrater.cluster;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;

/**
 * Writes one {@code cluster.fact_correction} row per administrator verdict, beside the decision the
 * grouping step made first. The membership row loses its scores on review; the original stays here.
 */
@Component
public class CorrectionRecorder {

    private final JdbcTemplate jdbc;

    public CorrectionRecorder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The grouping step's first decision on this article, with the scores of that decision. */
    public Original original(Long articleKey) {
        if (articleKey == null) {
            return Original.NONE;
        }
        List<Original> rows = jdbc.query("""
                SELECT a.action, a.event_key, a.detail, a.algorithm_version,
                       (SELECT t.object_score FROM cluster.fact_trace t
                         WHERE t.article_key = a.article_key AND t.rank_no = 0
                         ORDER BY t.trace_key FETCH FIRST 1 ROW ONLY) AS object_score,
                       (SELECT t.cosine FROM cluster.fact_trace t
                         WHERE t.article_key = a.article_key AND t.rank_no = 0
                         ORDER BY t.trace_key FETCH FIRST 1 ROW ONLY) AS cosine
                FROM cluster.fact_audit a
                WHERE a.article_key = ? AND a.actor = 'cluster'
                  AND a.action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE')
                ORDER BY a.audit_key
                FETCH FIRST 1 ROW ONLY
                """, (rs, row) -> new Original(
                rs.getString("action"),
                nullableLong(rs, "event_key"),
                nullableDouble(rs, "object_score"),
                nullableDouble(rs, "cosine"),
                "REVIEW".equals(rs.getString("action")) ? rs.getString("detail") : null,
                rs.getString("algorithm_version")), articleKey);
        return rows.isEmpty() ? Original.NONE : rows.get(0);
    }

    public void record(Correction correction) {
        Original original = correction.original() == null ? Original.NONE : correction.original();
        jdbc.update("""
                INSERT INTO cluster.fact_correction (
                    action_key, audit_key, kind, grouping_correction, review_verdict, answer, review_item,
                    article_key, story_key, subject_event_key, from_event_key, to_event_key, other_event_key,
                    original_decision, original_event_key, original_object_score, original_cosine, original_veto,
                    original_version, prior_state, new_state, origin, actor, note, occurred_at, backfilled)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE)
                """,
                bigint(correction.actionKey()),
                bigint(correction.auditKey()),
                correction.kind(),
                correction.groupingCorrection(),
                correction.reviewVerdict(),
                correction.answer(),
                correction.reviewItem(),
                bigint(correction.articleKey()),
                bigint(correction.storyKey()),
                bigint(correction.subjectEventKey()),
                bigint(correction.fromEventKey()),
                bigint(correction.toEventKey()),
                bigint(correction.otherEventKey()),
                original.decision(),
                bigint(original.eventKey()),
                decimal(original.objectScore()),
                decimal(original.cosine()),
                original.veto(),
                original.version(),
                correction.priorState(),
                correction.newState(),
                correction.origin() == null ? ReviewContext.REVIEW_QUEUE : correction.origin(),
                correction.actor() == null ? "unknown" : correction.actor(),
                correction.note(),
                new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE,
                        OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC)));
    }

    /** An undone change no longer counts as a correction or a review. */
    public void reverse(long actionKey) {
        jdbc.update("""
                UPDATE cluster.fact_correction SET reversed_at = ?
                WHERE action_key = ? AND reversed_at IS NULL
                """, new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE,
                OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC)), actionKey);
    }

    private static SqlParameterValue bigint(Long value) {
        return new SqlParameterValue(Types.BIGINT, value);
    }

    private static SqlParameterValue decimal(Double value) {
        return new SqlParameterValue(Types.DOUBLE, value);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    /** The decision the grouping step made first. {@link #NONE} when it never decided. */
    public record Original(String decision, Long eventKey, Double objectScore, Double cosine, String veto,
                           String version) {
        public static final Original NONE = new Original(null, null, null, null, null, null);
    }

    /** One verdict. {@code subjectEventKey} is the story the verdict is about. */
    public record Correction(
            Long actionKey,
            Long auditKey,
            String kind,
            boolean groupingCorrection,
            boolean reviewVerdict,
            String answer,
            String reviewItem,
            Long articleKey,
            Long storyKey,
            Long subjectEventKey,
            Long fromEventKey,
            Long toEventKey,
            Long otherEventKey,
            Original original,
            String priorState,
            String newState,
            String origin,
            String actor,
            String note) {
    }
}
