package com.newsrater.management;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Two flags computed from stored decisions, never from accuracy:
 * <ul>
 * <li>Possible mistake: an article the grouping step placed with an object score in [0.8, 0.9)
 * (a close call) or with the same subject and a different action, not yet confirmed by a review.</li>
 * <li>Possible duplicate stories: two groups opened within 48 hours in the last 7 days, each with a
 * grouped article, whose core headlines pass the step's own hold rule (a shared subject word and at
 * least two shared content words) or are identical, not yet marked as different.</li>
 * </ul>
 */
@Component
public class GroupingSignals {

    static final double BORDERLINE_LOW = 0.8;
    static final double BORDERLINE_HIGH = 0.9;

    private final JdbcTemplate jdbc;

    public GroupingSignals(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Mistake> possibleMistakes() {
        return jdbc.query("""
                SELECT m.membership_key, m.article_key, m.event_key, m.object_score, m.cosine, m.lemma_score,
                       m.shared_entities,
                       (SELECT MIN(x.occurred_at) FROM cluster.fact_audit x
                         WHERE x.article_key = m.article_key AND x.action = 'ASSIGN' AND x.actor = 'cluster') AS flagged_at
                FROM cluster.fact_membership m
                WHERE m.state = 'APPROVED'
                  AND m.actor = 'cluster'
                  AND m.duplicate_of IS NULL
                  AND m.event_key IS NOT NULL
                  AND ((m.object_score >= ? AND m.object_score < ?)
                       OR (m.object_score = 1 AND m.lemma_score = 0))
                  AND EXISTS (
                      SELECT 1 FROM cluster.fact_audit x
                      WHERE x.article_key = m.article_key AND x.action = 'ASSIGN' AND x.actor = 'cluster')
                  AND NOT EXISTS (
                      SELECT 1 FROM cluster.fact_correction c
                      WHERE c.article_key = m.article_key AND c.kind = 'CONFIRM_ARTICLE' AND c.reversed_at IS NULL)
                ORDER BY flagged_at, m.membership_key
                """, (rs, row) -> {
            double objectScore = rs.getDouble("object_score");
            String reason = objectScore >= BORDERLINE_LOW && objectScore < BORDERLINE_HIGH
                    ? "BORDERLINE_MATCH" : "SAME_SUBJECT_DIFFERENT_ACTION";
            return new Mistake(
                    rs.getLong("membership_key"),
                    rs.getLong("article_key"),
                    rs.getLong("event_key"),
                    objectScore,
                    Rates.nullableDouble(rs, "cosine"),
                    reason,
                    rs.getString("shared_entities"),
                    Rates.instant(rs, "flagged_at"));
        }, BORDERLINE_LOW, BORDERLINE_HIGH);
    }

    public List<Duplicate> possibleDuplicates(Instant now) {
        Instant since = now.minus(Duration.ofDays(7));
        List<Duplicate> pairs = new ArrayList<>(jdbc.query("""
                SELECT p1.event_key AS first_event, p2.event_key AS second_event,
                       SUM(CASE WHEN p1.kind = 'object' THEN 1 ELSE 0 END) AS shared_object,
                       SUM(CASE WHEN p1.kind = 'content' THEN 1 ELSE 0 END) AS shared_content,
                       MAX(e1.opened_at) AS first_opened, MAX(e2.opened_at) AS second_opened
                FROM cluster.fact_posting p1
                JOIN cluster.fact_posting p2
                  ON p2.token = p1.token AND p2.kind = p1.kind AND p2.event_key > p1.event_key
                JOIN cluster.dim_event e1 ON e1.event_key = p1.event_key
                JOIN cluster.dim_event e2 ON e2.event_key = p2.event_key
                WHERE p1.kind IN ('object', 'content')
                  AND COALESCE(e1.published_at, e1.opened_at) >= ?
                  AND COALESCE(e2.published_at, e2.opened_at) >= ?
                  AND ABS(EXTRACT(EPOCH FROM COALESCE(e1.published_at, e1.opened_at))
                        - EXTRACT(EPOCH FROM COALESCE(e2.published_at, e2.opened_at))) <= 172800
                GROUP BY p1.event_key, p2.event_key
                HAVING SUM(CASE WHEN p1.kind = 'object' THEN 1 ELSE 0 END) >= 1
                   AND SUM(CASE WHEN p1.kind = 'content' THEN 1 ELSE 0 END) >= 2
                """, (rs, row) -> new Duplicate(
                rs.getLong("first_event"),
                rs.getLong("second_event"),
                rs.getInt("shared_object"),
                rs.getInt("shared_content"),
                false,
                later(Rates.instant(rs, "first_opened"), Rates.instant(rs, "second_opened"))),
                Rates.ts(since), Rates.ts(since)));
        pairs.addAll(jdbc.query("""
                SELECT e1.event_key AS first_event, e2.event_key AS second_event,
                       e1.opened_at AS first_opened, e2.opened_at AS second_opened
                FROM cluster.dim_event e1
                JOIN cluster.fact_feature f1 ON f1.article_key = e1.core_article_key AND f1.embedder_version = 'hashing-v1'
                JOIN cluster.fact_feature f2 ON f2.normalized_headline = f1.normalized_headline
                                            AND f2.embedder_version = 'hashing-v1'
                JOIN cluster.dim_event e2 ON e2.core_article_key = f2.article_key AND e2.event_key > e1.event_key
                WHERE COALESCE(e1.published_at, e1.opened_at) >= ?
                  AND COALESCE(e2.published_at, e2.opened_at) >= ?
                  AND ABS(EXTRACT(EPOCH FROM COALESCE(e1.published_at, e1.opened_at))
                        - EXTRACT(EPOCH FROM COALESCE(e2.published_at, e2.opened_at))) <= 172800
                """, (rs, row) -> new Duplicate(
                rs.getLong("first_event"),
                rs.getLong("second_event"),
                0,
                0,
                true,
                later(Rates.instant(rs, "first_opened"), Rates.instant(rs, "second_opened"))),
                Rates.ts(since), Rates.ts(since)));
        if (pairs.isEmpty()) {
            return List.of();
        }
        java.util.Set<Long> grouped = new java.util.HashSet<>(jdbc.queryForList("""
                SELECT DISTINCT event_key FROM cluster.fact_membership
                WHERE state = 'APPROVED' AND event_key IS NOT NULL
                """, Long.class));
        java.util.Set<String> different = new java.util.HashSet<>(jdbc.queryForList("""
                SELECT CAST(LEAST(subject_event_key, other_event_key) AS VARCHAR(20)) || '-'
                       || CAST(GREATEST(subject_event_key, other_event_key) AS VARCHAR(20))
                FROM cluster.fact_correction
                WHERE kind = 'MARK_DIFFERENT' AND reversed_at IS NULL
                  AND subject_event_key IS NOT NULL AND other_event_key IS NOT NULL
                """, String.class));
        java.util.Map<String, Duplicate> unique = new java.util.LinkedHashMap<>();
        for (Duplicate pair : pairs) {
            if (!grouped.contains(pair.firstEvent()) || !grouped.contains(pair.secondEvent())) {
                continue;
            }
            String key = pair.firstEvent() + "-" + pair.secondEvent();
            if (different.contains(key)) {
                continue;
            }
            unique.merge(key, pair, (left, right) -> left.identical() ? left : right.identical() ? right : left);
        }
        List<Duplicate> result = new ArrayList<>(unique.values());
        result.sort(java.util.Comparator
                .comparing(Duplicate::flaggedAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                .thenComparingLong(Duplicate::firstEvent)
                .thenComparingLong(Duplicate::secondEvent));
        return result;
    }

    private static Instant later(Instant left, Instant right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isAfter(right) ? left : right;
    }

    public record Mistake(
            long membershipKey,
            long articleKey,
            long eventKey,
            double objectScore,
            Double cosine,
            String reason,
            String sharedEntities,
            Instant flaggedAt) {
    }

    public record Duplicate(
            long firstEvent, long secondEvent, int sharedObject, int sharedContent, boolean identical,
            Instant flaggedAt) {
    }
}
