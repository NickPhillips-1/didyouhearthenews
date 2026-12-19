package com.newsrater.management;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The evaluation dataset: article pairs drawn for review, the answers given, benchmark replays, and
 * the one administrator setting. Every row is kept. A relabel supersedes the earlier answer and both
 * stay, and each answer keeps the prediction that was current when the pair was drawn, so a later
 * correction never rewrites what was measured.
 */
@Component
class EvaluationStore {

    static final String SAME = "SAME";
    static final String DIFFERENT = "DIFFERENT";
    static final String NOT_SURE = "NOT_SURE";
    static final String SKIP = "SKIP";
    static final String DAILY_PAIRS = "evaluation.daily-pairs";

    private final JdbcTemplate jdbc;

    EvaluationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Pair(
            long pairKey,
            long leftArticleKey,
            long rightArticleKey,
            String samplingMethod,
            boolean representative,
            long stratumPopulation,
            boolean predictedSame,
            Long leftEventKey,
            Long rightEventKey,
            Double cosine,
            Double objectScore,
            String algorithmVersion,
            LocalDate sampledOn,
            boolean inBenchmark) {
    }

    record Label(long labelKey, long pairKey, String answer, Instant labeledAt) {
    }

    /** A pair the sampler wants to store, before it has a key. */
    record Draw(
            long leftArticleKey,
            long rightArticleKey,
            String samplingMethod,
            boolean representative,
            long stratumPopulation,
            boolean predictedSame,
            Long leftEventKey,
            Long rightEventKey,
            Double cosine,
            Double objectScore) {
    }

    long insert(Draw draw, String versionId, LocalDate day, Instant now) {
        jdbc.update("""
                INSERT INTO cluster.fact_evaluation_pair (
                    left_article_key, right_article_key, sampling_method, representative, stratum_population,
                    predicted_same, left_event_key, right_event_key, cosine, object_score, algorithm_version,
                    sampled_on, created_at, in_benchmark, benchmark_added_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, NULL)
                """,
                draw.leftArticleKey(),
                draw.rightArticleKey(),
                draw.samplingMethod(),
                draw.representative(),
                draw.stratumPopulation(),
                draw.predictedSame(),
                Rates.bigint(draw.leftEventKey()),
                Rates.bigint(draw.rightEventKey()),
                draw.cosine(),
                draw.objectScore(),
                versionId,
                day,
                Rates.ts(now));
        Long key = jdbc.queryForObject("""
                SELECT MAX(pair_key) FROM cluster.fact_evaluation_pair
                WHERE left_article_key = ? AND right_article_key = ? AND sampled_on = ?
                """, Long.class, draw.leftArticleKey(), draw.rightArticleKey(), day);
        return key == null ? 0L : key;
    }

    List<Pair> pairsOn(LocalDate day) {
        return jdbc.query("""
                SELECT * FROM cluster.fact_evaluation_pair WHERE sampled_on = ? ORDER BY pair_key
                """, EvaluationStore::pair, day);
    }

    Pair pair(long pairKey) {
        List<Pair> pairs = jdbc.query(
                "SELECT * FROM cluster.fact_evaluation_pair WHERE pair_key = ?", EvaluationStore::pair, pairKey);
        return pairs.isEmpty() ? null : pairs.get(0);
    }

    List<Pair> benchmarkPairs() {
        return jdbc.query("""
                SELECT * FROM cluster.fact_evaluation_pair WHERE in_benchmark = TRUE
                ORDER BY benchmark_added_at, pair_key
                """, EvaluationStore::pair);
    }

    /** Article pairs already drawn, as {@code left-right}, so a pair is never drawn twice. */
    java.util.Set<String> alreadyDrawn() {
        return new java.util.HashSet<>(jdbc.queryForList("""
                SELECT CAST(left_article_key AS VARCHAR(20)) || '-' || CAST(right_article_key AS VARCHAR(20))
                FROM cluster.fact_evaluation_pair
                """, String.class));
    }

    /** The current answer for each of these pairs. A superseded answer is not current. */
    Map<Long, Label> currentLabels(List<Long> pairKeys) {
        Map<Long, Label> labels = new HashMap<>();
        if (pairKeys.isEmpty()) {
            return labels;
        }
        for (List<Long> chunk : StoryMembers.chunks(pairKeys)) {
            jdbc.query("""
                    SELECT label_key, pair_key, answer, labeled_at
                    FROM cluster.fact_evaluation_label
                    WHERE superseded_by IS NULL AND pair_key IN (%s)
                    """.formatted(StoryMembers.marks(chunk.size())), rs -> {
                labels.put(rs.getLong("pair_key"), new Label(
                        rs.getLong("label_key"),
                        rs.getLong("pair_key"),
                        rs.getString("answer"),
                        Rates.instant(rs, "labeled_at")));
            }, chunk.toArray());
        }
        return labels;
    }

    /**
     * Stores one answer. An earlier answer for the same pair is marked superseded and kept, so the
     * history of what a person said stays complete.
     */
    long label(Pair pair, String answer, String reviewer, Instant now) {
        jdbc.update("""
                INSERT INTO cluster.fact_evaluation_label (
                    pair_key, answer, reviewer, labeled_at, predicted_same, cosine, algorithm_version,
                    sampling_method, superseded_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL)
                """,
                pair.pairKey(),
                answer,
                reviewer,
                Rates.ts(now),
                pair.predictedSame(),
                pair.cosine(),
                pair.algorithmVersion(),
                pair.samplingMethod());
        Long key = jdbc.queryForObject(
                "SELECT MAX(label_key) FROM cluster.fact_evaluation_label WHERE pair_key = ?",
                Long.class, pair.pairKey());
        long labelKey = key == null ? 0L : key;
        jdbc.update("""
                UPDATE cluster.fact_evaluation_label SET superseded_by = ?
                WHERE pair_key = ? AND label_key <> ? AND superseded_by IS NULL
                """, labelKey, pair.pairKey(), labelKey);
        return labelKey;
    }

    /**
     * Answered representative pairs in a window, for the accuracy estimates. "I'm not sure" and
     * "Skip" never reach this list, and neither does a targeted pair.
     */
    List<EvaluationEstimator.Answer> representativeAnswers(Instant from, Instant to) {
        return jdbc.query("""
                SELECT p.sampled_on AS sampled_day, l.sampling_method AS stratum, p.stratum_population AS population,
                       l.answer AS answer
                FROM cluster.fact_evaluation_label l
                JOIN cluster.fact_evaluation_pair p ON p.pair_key = l.pair_key
                WHERE l.superseded_by IS NULL
                  AND p.representative = TRUE
                  AND l.answer IN ('SAME', 'DIFFERENT')
                  AND l.labeled_at >= ? AND l.labeled_at < ?
                """, (rs, row) -> new EvaluationEstimator.Answer(
                rs.getObject("sampled_day", LocalDate.class),
                rs.getString("stratum"),
                rs.getLong("population"),
                SAME.equals(rs.getString("answer"))),
                Rates.ts(from), Rates.ts(to));
    }

    /** Answers on the frozen benchmark, whenever they were given. */
    List<EvaluationEstimator.Answer> benchmarkAnswers() {
        return jdbc.query("""
                SELECT p.sampled_on AS sampled_day, l.sampling_method AS stratum, p.stratum_population AS population,
                       l.answer AS answer
                FROM cluster.fact_evaluation_label l
                JOIN cluster.fact_evaluation_pair p ON p.pair_key = l.pair_key
                WHERE l.superseded_by IS NULL AND p.in_benchmark = TRUE AND p.representative = TRUE
                  AND l.answer IN ('SAME', 'DIFFERENT')
                """, (rs, row) -> new EvaluationEstimator.Answer(
                rs.getObject("sampled_day", LocalDate.class),
                rs.getString("stratum"),
                rs.getLong("population"),
                SAME.equals(rs.getString("answer"))));
    }

    /** Counts of answers in a window: representative same/different, not sure, skip, and targeted. */
    long[] answerCounts(Instant from, Instant to) {
        long[] counts = jdbc.query("""
                SELECT SUM(CASE WHEN p.representative AND l.answer IN ('SAME', 'DIFFERENT') THEN 1 ELSE 0 END) AS counted,
                       SUM(CASE WHEN l.answer = 'NOT_SURE' THEN 1 ELSE 0 END) AS unsure,
                       SUM(CASE WHEN l.answer = 'SKIP' THEN 1 ELSE 0 END) AS skipped,
                       SUM(CASE WHEN p.representative = FALSE AND l.answer IN ('SAME', 'DIFFERENT') THEN 1 ELSE 0 END)
                           AS targeted
                FROM cluster.fact_evaluation_label l
                JOIN cluster.fact_evaluation_pair p ON p.pair_key = l.pair_key
                WHERE l.superseded_by IS NULL AND l.labeled_at >= ? AND l.labeled_at < ?
                """, rs -> rs.next()
                ? new long[] {rs.getLong("counted"), rs.getLong("unsure"), rs.getLong("skipped"), rs.getLong("targeted")}
                : new long[] {0, 0, 0, 0}, Rates.ts(from), Rates.ts(to));
        return counts == null ? new long[] {0, 0, 0, 0} : counts;
    }

    /** Answered representative pairs per day, for the accuracy chart. */
    Map<LocalDate, List<EvaluationEstimator.Answer>> answersByDay(Instant from, Instant to) {
        Map<LocalDate, List<EvaluationEstimator.Answer>> byDay = new java.util.TreeMap<>();
        for (EvaluationEstimator.Answer answer : representativeAnswers(from, to)) {
            byDay.computeIfAbsent(answer.day(), ignored -> new ArrayList<>()).add(answer);
        }
        return byDay;
    }

    /** Adds answered representative pairs to the fixed benchmark until it is full, then stops. */
    int fillBenchmark(int size, Instant now) {
        long existing = benchmarkCount();
        if (existing >= size) {
            return 0;
        }
        List<Long> candidates = jdbc.queryForList("""
                SELECT p.pair_key
                FROM cluster.fact_evaluation_pair p
                JOIN cluster.fact_evaluation_label l ON l.pair_key = p.pair_key AND l.superseded_by IS NULL
                WHERE p.in_benchmark = FALSE AND p.representative = TRUE
                  AND l.answer IN ('SAME', 'DIFFERENT')
                ORDER BY l.labeled_at, p.pair_key
                """, Long.class);
        int added = 0;
        for (Long pairKey : candidates) {
            if (existing + added >= size) {
                break;
            }
            jdbc.update("""
                    UPDATE cluster.fact_evaluation_pair SET in_benchmark = TRUE, benchmark_added_at = ?
                    WHERE pair_key = ?
                    """, Rates.ts(now), pairKey);
            added++;
        }
        return added;
    }

    long benchmarkCount() {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_evaluation_pair WHERE in_benchmark = TRUE", Long.class);
        return count == null ? 0L : count;
    }

    /** When the benchmark reached its size and froze, or null while it is still filling. */
    Instant benchmarkFrozenAt(int size) {
        if (benchmarkCount() < size) {
            return null;
        }
        return jdbc.query(
                "SELECT MAX(benchmark_added_at) AS at FROM cluster.fact_evaluation_pair WHERE in_benchmark = TRUE",
                rs -> rs.next() ? Rates.instant(rs, "at") : null);
    }

    void saveBenchmarkResult(String versionId, long pairKey, boolean predictedSame, Double objectScore,
                             Double cosine, Instant now) {
        int updated = jdbc.update("""
                UPDATE cluster.fact_benchmark_result
                SET predicted_same = ?, object_score = ?, cosine = ?, computed_at = ?
                WHERE version_id = ? AND pair_key = ?
                """, predictedSame, objectScore, cosine, Rates.ts(now), versionId, pairKey);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO cluster.fact_benchmark_result (
                        version_id, pair_key, predicted_same, object_score, cosine, computed_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, versionId, pairKey, predictedSame, objectScore, cosine, Rates.ts(now));
        }
    }

    /** One version's replayed predictions on the benchmark, by pair. */
    Map<Long, Boolean> benchmarkResults(String versionId) {
        Map<Long, Boolean> results = new HashMap<>();
        jdbc.query("""
                SELECT pair_key, predicted_same FROM cluster.fact_benchmark_result WHERE version_id = ?
                """, rs -> {
            results.put(rs.getLong("pair_key"), rs.getBoolean("predicted_same"));
        }, versionId);
        return results;
    }

    long benchmarkResultCount(String versionId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_benchmark_result WHERE version_id = ?", Long.class, versionId);
        return count == null ? 0L : count;
    }

    /** The human answer for each benchmark pair: true for same event, false for different. */
    Map<Long, Boolean> benchmarkTruth() {
        Map<Long, Boolean> truth = new HashMap<>();
        jdbc.query("""
                SELECT l.pair_key, l.answer
                FROM cluster.fact_evaluation_label l
                JOIN cluster.fact_evaluation_pair p ON p.pair_key = l.pair_key
                WHERE l.superseded_by IS NULL AND p.in_benchmark = TRUE AND l.answer IN ('SAME', 'DIFFERENT')
                """, rs -> {
            truth.put(rs.getLong("pair_key"), SAME.equals(rs.getString("answer")));
        });
        return truth;
    }

    Integer setting(String key) {
        List<Integer> values = jdbc.query(
                "SELECT setting_value FROM cluster.dim_management_setting WHERE setting_key = ?",
                (rs, row) -> {
                    try {
                        return Integer.valueOf(rs.getString("setting_value").trim());
                    } catch (NumberFormatException ex) {
                        return null;
                    }
                }, key);
        return values.isEmpty() ? null : values.get(0);
    }

    void saveSetting(String key, int value, String actor, Instant now) {
        String next = Integer.toString(value);
        String previous = jdbc.query("""
                SELECT setting_value FROM cluster.dim_management_setting WHERE setting_key = ?
                """, rs -> rs.next() ? rs.getString("setting_value") : null, key);
        if (next.equals(previous)) {
            return;
        }
        int updated = jdbc.update("""
                UPDATE cluster.dim_management_setting SET setting_value = ?, updated_by = ?, updated_at = ?
                WHERE setting_key = ?
                """, next, actor, Rates.ts(now), key);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO cluster.dim_management_setting (setting_key, setting_value, updated_by, updated_at)
                    VALUES (?, ?, ?, ?)
                    """, key, next, actor, Rates.ts(now));
        }
        jdbc.update("""
                INSERT INTO cluster.fact_config_audit (setting_key, previous_value, updated_value, actor, occurred_at)
                VALUES (?, ?, ?, ?, ?)
                """, key, previous, next, actor, Rates.ts(now));
    }

    private static Pair pair(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Pair(
                rs.getLong("pair_key"),
                rs.getLong("left_article_key"),
                rs.getLong("right_article_key"),
                rs.getString("sampling_method"),
                rs.getBoolean("representative"),
                rs.getLong("stratum_population"),
                rs.getBoolean("predicted_same"),
                Rates.nullableLong(rs, "left_event_key"),
                Rates.nullableLong(rs, "right_event_key"),
                Rates.nullableDouble(rs, "cosine"),
                Rates.nullableDouble(rs, "object_score"),
                rs.getString("algorithm_version"),
                rs.getObject("sampled_on", LocalDate.class),
                rs.getBoolean("in_benchmark"));
    }
}
