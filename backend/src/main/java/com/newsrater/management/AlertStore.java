package com.newsrater.management;

import com.newsrater.dto.ManagementFactorDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Changes in performance as stored rows in {@code cluster.fact_monitor_alert}, and the stories behind
 * a measurement. The same story lookup answers "show me the stories behind this chart point", so
 * clicking a point and reading an alert's examples list the same rows.
 *
 * <p>An alert is a record of something worth checking. Writing one changes nothing about collecting,
 * grouping, or publishing.
 */
@Component
class AlertStore {

    /** An alert names at most this many example stories. */
    private static final int EXAMPLES = 5;

    private final JdbcTemplate jdbc;

    AlertStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Alert(
            long id,
            String metricCode,
            String category,
            String status,
            Instant startedAt,
            Instant lastSeenAt,
            Instant clearedAt,
            Double previousValue,
            Double currentValue,
            Long previousSample,
            Long currentSample,
            Long affectedArticles,
            String factors,
            String exampleRefs,
            String versionBefore,
            String versionAfter) {
    }

    Alert open(String metricCode) {
        List<Alert> open = jdbc.query("""
                SELECT * FROM cluster.fact_monitor_alert
                WHERE metric_code = ? AND cleared_at IS NULL
                ORDER BY started_at DESC
                """, AlertStore::alert, metricCode);
        return open.isEmpty() ? null : open.get(0);
    }

    List<Alert> openAlerts() {
        return jdbc.query(
                "SELECT * FROM cluster.fact_monitor_alert WHERE cleared_at IS NULL ORDER BY started_at DESC",
                AlertStore::alert);
    }

    /** Alerts that were open at any point inside the window, newest first. */
    List<Alert> alertsIn(Instant from, Instant to) {
        return jdbc.query("""
                SELECT * FROM cluster.fact_monitor_alert
                WHERE started_at < ? AND (cleared_at IS NULL OR cleared_at >= ?)
                ORDER BY started_at DESC
                """, AlertStore::alert, Rates.ts(to), Rates.ts(from));
    }

    long openAlert(Alert alert) {
        jdbc.update("""
                INSERT INTO cluster.fact_monitor_alert (
                    metric_code, category, status, started_at, last_seen_at, cleared_at, previous_value,
                    current_value, previous_sample, current_sample, affected_articles, factors, example_refs,
                    version_before, version_after)
                VALUES (?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                alert.metricCode(),
                alert.category(),
                alert.status(),
                Rates.ts(alert.startedAt()),
                Rates.ts(alert.lastSeenAt()),
                alert.previousValue(),
                alert.currentValue(),
                Rates.bigint(alert.previousSample()),
                Rates.bigint(alert.currentSample()),
                Rates.bigint(alert.affectedArticles()),
                alert.factors(),
                alert.exampleRefs(),
                alert.versionBefore(),
                alert.versionAfter());
        Long key = jdbc.queryForObject("""
                SELECT MAX(alert_key) FROM cluster.fact_monitor_alert WHERE metric_code = ?
                """, Long.class, alert.metricCode());
        return key == null ? 0L : key;
    }

    void update(long id, Alert alert) {
        jdbc.update("""
                UPDATE cluster.fact_monitor_alert
                SET status = ?, last_seen_at = ?, previous_value = ?, current_value = ?, previous_sample = ?,
                    current_sample = ?, affected_articles = ?, factors = ?, example_refs = ?,
                    version_before = ?, version_after = ?
                WHERE alert_key = ?
                """,
                alert.status(),
                Rates.ts(alert.lastSeenAt()),
                alert.previousValue(),
                alert.currentValue(),
                Rates.bigint(alert.previousSample()),
                Rates.bigint(alert.currentSample()),
                Rates.bigint(alert.affectedArticles()),
                alert.factors(),
                alert.exampleRefs(),
                alert.versionBefore(),
                alert.versionAfter(),
                id);
    }

    void clear(long id, Instant at) {
        jdbc.update(
                "UPDATE cluster.fact_monitor_alert SET cleared_at = ?, last_seen_at = ? WHERE alert_key = ?",
                Rates.ts(at), Rates.ts(at), id);
    }

    /** {@code code|subject|count|at} per line. The page turns each line into its own sentence. */
    static String encodeFactors(List<ManagementFactorDto> factors) {
        if (factors == null || factors.isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>(factors.size());
        for (ManagementFactorDto factor : factors) {
            lines.add(String.join("|",
                    factor.code(),
                    factor.subject() == null ? "" : factor.subject().replace('|', ' '),
                    factor.count() == null ? "" : Long.toString(factor.count()),
                    factor.at() == null ? "" : factor.at()));
        }
        String encoded = String.join("\n", lines);
        return encoded.length() <= 4000 ? encoded : encoded.substring(0, 4000);
    }

    static List<ManagementFactorDto> decodeFactors(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return List.of();
        }
        List<ManagementFactorDto> factors = new ArrayList<>();
        for (String line : encoded.split("\n")) {
            String[] parts = line.split("\\|", -1);
            if (parts.length < 4 || parts[0].isBlank()) {
                continue;
            }
            Long count;
            try {
                count = parts[2].isBlank() ? null : Long.valueOf(parts[2]);
            } catch (NumberFormatException ignored) {
                count = null;
            }
            factors.add(new ManagementFactorDto(
                    parts[0],
                    parts[1].isBlank() ? null : parts[1],
                    count,
                    parts[3].isBlank() ? null : parts[3]));
        }
        return List.copyOf(factors);
    }

    static List<String> decodeRefs(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return List.of();
        }
        List<String> refs = new ArrayList<>();
        for (String ref : encoded.split(",")) {
            if (!ref.isBlank()) {
                refs.add(ref.trim());
            }
        }
        return List.copyOf(refs);
    }

    /** Up to five stories behind a measurement, as story refs. */
    List<String> exampleRefs(String metricCode, Instant from, Instant to) {
        return refs(events(metricCode, from, to, EXAMPLES));
    }

    /** Story refs for groups: the public story when there is one, else the group itself. */
    List<String> refs(List<Long> eventKeys) {
        if (eventKeys.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> stories = new HashMap<>();
        for (List<Long> chunk : StoryMembers.chunks(eventKeys)) {
            jdbc.query("""
                    SELECT event_key, story_key FROM cluster.dim_event WHERE event_key IN (%s)
                    """.formatted(StoryMembers.marks(chunk.size())), rs -> {
                Long storyKey = Rates.nullableLong(rs, "story_key");
                if (storyKey != null) {
                    stories.put(rs.getLong("event_key"), storyKey);
                }
            }, chunk.toArray());
        }
        List<String> refs = new ArrayList<>(eventKeys.size());
        for (Long eventKey : eventKeys) {
            Long storyKey = stories.get(eventKey);
            refs.add(storyKey == null ? Refs.event(eventKey) : Refs.story(storyKey));
        }
        return List.copyOf(refs);
    }

    /**
     * The groups a measurement was computed from, newest first. A measurement with no story behind it
     * (a collection failure, an article the step could not process) answers with an empty list rather
     * than an unrelated story.
     */
    List<Long> events(String metricCode, Instant from, Instant to, int limit) {
        String sql = eventSql(metricCode);
        if (sql == null) {
            return List.of();
        }
        return jdbc.queryForList(sql + " FETCH FIRST %d ROWS ONLY".formatted(Math.max(1, limit)),
                Long.class, Rates.ts(from), Rates.ts(to));
    }

    long eventCount(String metricCode, Instant from, Instant to) {
        String sql = eventSql(metricCode);
        if (sql == null) {
            return 0L;
        }
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (%s) behind".formatted(sql), Long.class, Rates.ts(from), Rates.ts(to));
        return count == null ? 0L : count;
    }

    private static String eventSql(String metricCode) {
        MetricCatalog.Metric metric = MetricCatalog.metric(metricCode);
        if (metric == null || !metric.available()) {
            return null;
        }
        return switch (metricCode) {
            case "single_article_share", "average_story_size", "median_story_size", "largest_story",
                 "multi_source_share", "started_new" -> """
                    SELECT a.event_key FROM cluster.fact_audit a
                    WHERE a.actor = 'cluster' AND a.action = 'CREATE' AND a.event_key IS NOT NULL
                      AND a.occurred_at >= ? AND a.occurred_at < ?
                    ORDER BY a.occurred_at DESC""";
            case "joined_existing", "duplicate_articles" -> """
                    SELECT DISTINCT a.event_key FROM cluster.fact_audit a
                    WHERE a.actor = 'cluster' AND a.action IN ('ASSIGN', 'DEDUPE') AND a.event_key IS NOT NULL
                      AND a.occurred_at >= ? AND a.occurred_at < ?
                    ORDER BY a.event_key DESC""";
            case "held_for_review_share" -> """
                    SELECT DISTINCT a.event_key FROM cluster.fact_audit a
                    WHERE a.actor = 'cluster' AND a.action = 'REVIEW' AND a.event_key IS NOT NULL
                      AND a.occurred_at >= ? AND a.occurred_at < ?
                    ORDER BY a.event_key DESC""";
            case "similarity_within", "borderline_share", "decision_time" -> """
                    SELECT DISTINCT t.event_key FROM cluster.fact_trace t
                    WHERE t.rank_no = 0 AND t.event_key IS NOT NULL
                      AND t.occurred_at >= ? AND t.occurred_at < ?
                    ORDER BY t.event_key DESC""";
            case "similarity_between" -> """
                    SELECT DISTINCT t.event_key FROM cluster.fact_trace t
                    WHERE t.rank_no = 1 AND t.chosen = FALSE AND t.event_key IS NOT NULL
                      AND t.occurred_at >= ? AND t.occurred_at < ?
                    ORDER BY t.event_key DESC""";
            case "moved_between", "stories_corrected", "precision", "recall", "f1", "incorrect_merges",
                 "incorrect_splits" -> """
                    SELECT DISTINCT c.subject_event_key AS event_key FROM cluster.fact_correction c
                    WHERE c.review_verdict = TRUE AND c.reversed_at IS NULL AND c.subject_event_key IS NOT NULL
                      AND c.occurred_at >= ? AND c.occurred_at < ?
                    ORDER BY c.subject_event_key DESC""";
            case "possible_incorrect_merges" -> """
                    SELECT DISTINCT m.event_key FROM cluster.fact_membership m
                    JOIN ingest.dim_article d ON d.article_key = m.article_key
                    WHERE m.state = 'APPROVED' AND m.actor = 'cluster' AND m.duplicate_of IS NULL
                      AND m.object_score >= 0.8 AND m.object_score < 0.9 AND m.event_key IS NOT NULL
                      AND d.inserted_at >= ? AND d.inserted_at < ?
                    ORDER BY m.event_key DESC""";
            case "possible_missed_matches" -> """
                    SELECT DISTINCT m.event_key FROM cluster.fact_membership m
                    JOIN ingest.dim_article d ON d.article_key = m.article_key
                    WHERE m.state = 'PENDING' AND m.event_key IS NOT NULL
                      AND d.inserted_at >= ? AND d.inserted_at < ?
                    ORDER BY m.event_key DESC""";
            case "articles_collected", "articles_per_source", "active_sources", "top_source_share",
                 "source_mix_change", "headline_words", "missing_headlines", "missing_photos",
                 "vocabulary_change" -> """
                    SELECT DISTINCT m.event_key FROM ingest.dim_article d
                    JOIN cluster.fact_membership m ON m.article_key = d.article_key
                    WHERE m.event_key IS NOT NULL AND d.inserted_at >= ? AND d.inserted_at < ?
                    ORDER BY m.event_key DESC""";
            default -> null;
        };
    }

    private static Alert alert(ResultSet rs, int row) throws SQLException {
        return new Alert(
                rs.getLong("alert_key"),
                rs.getString("metric_code"),
                rs.getString("category"),
                rs.getString("status"),
                Rates.instant(rs, "started_at"),
                Rates.instant(rs, "last_seen_at"),
                Rates.instant(rs, "cleared_at"),
                Rates.nullableDouble(rs, "previous_value"),
                Rates.nullableDouble(rs, "current_value"),
                Rates.nullableLong(rs, "previous_sample"),
                Rates.nullableLong(rs, "current_sample"),
                Rates.nullableLong(rs, "affected_articles"),
                rs.getString("factors"),
                rs.getString("example_refs"),
                rs.getString("version_before"),
                rs.getString("version_after"));
    }
}
