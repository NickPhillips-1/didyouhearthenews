package com.newsrater.management;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Bucketed measurements from timestamped rows, and the stored points in {@code cluster.fact_monitor_point}.
 * Buckets are UTC hours or days ({@code FLOOR(EXTRACT(EPOCH FROM t) / size)}). Every aggregation runs
 * in SQL over an indexed time range; only the 48-hour group cohorts and headline tokens are folded in Java.
 */
@Component
class MonitoringStore {

    static final String HOUR = "HOUR";
    static final String DAY = "DAY";
    static final Duration COHORT = Duration.ofHours(48);

    private final JdbcTemplate jdbc;

    MonitoringStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One bucket value. numerator and sample are null for plain counts. */
    record Agg(Double value, Double numerator, Long sample) {
        static Agg count(long count) {
            return new Agg((double) count, null, null);
        }

        static Agg ratio(double numerator, long sample) {
            return new Agg(sample > 0 ? Rates.ratio(numerator, sample) : null, numerator, sample);
        }
    }

    record Stored(Instant at, Double value, Double numerator, Long sample, boolean backfilled) {
    }

    /** A 48-hour group cohort: the group a CREATE opened, its size, and how many news sources joined. */
    record Cohort(long eventKey, Instant createdAt, int size, int publishers) {
    }

    static long seconds(String bucket) {
        return DAY.equals(bucket) ? 86_400L : 3_600L;
    }

    static Instant floor(Instant at, String bucket) {
        long size = seconds(bucket);
        return Instant.ofEpochSecond(Math.floorDiv(at.getEpochSecond(), size) * size);
    }

    static List<Instant> buckets(Instant from, Instant to, String bucket) {
        List<Instant> starts = new ArrayList<>();
        Duration step = Duration.ofSeconds(seconds(bucket));
        for (Instant at = floor(from, bucket); at.isBefore(to); at = at.plus(step)) {
            starts.add(at);
        }
        return starts;
    }

    /** Every stored metric for buckets that start in [from, to). Current-state metrics are not included. */
    Map<String, Map<Instant, Agg>> compute(Instant from, Instant to, String bucket) {
        long size = seconds(bucket);
        Map<String, Map<Instant, Agg>> out = new HashMap<>();
        Map<Instant, long[]> decisions = new HashMap<>();
        jdbc.query("""
                SELECT b, action, COUNT(*) AS n FROM (
                    SELECT %s AS b, action FROM cluster.fact_audit
                    WHERE actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'REVIEW', 'PURGE')
                      AND occurred_at >= ? AND occurred_at < ?) x
                GROUP BY b, action
                """.formatted(bucketOf("occurred_at", size)), rs -> {
            long[] row = decisions.computeIfAbsent(start(rs.getLong("b"), size), ignored -> new long[5]);
            int slot = switch (rs.getString("action")) {
                case "CREATE" -> 0;
                case "ASSIGN" -> 1;
                case "DEDUPE" -> 2;
                case "REVIEW" -> 3;
                default -> 4;
            };
            row[slot] += rs.getLong("n");
        }, Rates.ts(from), Rates.ts(to));
        Map<Instant, Long> purges = new HashMap<>();
        decisions.forEach((at, row) -> {
            long all = row[0] + row[1] + row[2] + row[3];
            put(out, "started_new", at, Agg.count(row[0]));
            put(out, "joined_existing", at, Agg.count(row[1] + row[2]));
            put(out, "held_for_review_share", at, Agg.ratio(row[3], all));
            put(out, "duplicate_articles", at, Agg.ratio(row[2], all));
            purges.put(at, row[4]);
        });

        jdbc.query("""
                SELECT b, COUNT(*) AS n FROM (
                    SELECT %s AS b FROM cluster.fact_correction
                    WHERE kind = 'MOVE_ARTICLE' AND reversed_at IS NULL AND occurred_at >= ? AND occurred_at < ?) x
                GROUP BY b
                """.formatted(bucketOf("occurred_at", size)), rs -> {
            put(out, "moved_between", start(rs.getLong("b"), size), Agg.count(rs.getLong("n")));
        }, Rates.ts(from), Rates.ts(to));

        jdbc.query("""
                SELECT b,
                       SUM(CASE WHEN assign_match THEN 1 ELSE 0 END) AS assigns,
                       SUM(CASE WHEN assign_match AND cosine IS NOT NULL THEN cosine ELSE 0 END) AS cos_sum,
                       SUM(CASE WHEN assign_match AND cosine IS NOT NULL THEN 1 ELSE 0 END) AS cos_n,
                       SUM(CASE WHEN assign_match AND object_score >= 0.8 AND object_score < 0.9 AND NOT twin
                                THEN 1 ELSE 0 END) AS borderline,
                       SUM(COALESCE(elapsed_ms, 0)) AS ms_sum,
                       SUM(CASE WHEN elapsed_ms IS NULL THEN 0 ELSE 1 END) AS ms_n
                FROM (
                    SELECT %s AS b, t.assign_match, t.cosine, t.object_score, t.elapsed_ms,
                           EXISTS (SELECT 1 FROM cluster.fact_trace c
                                   WHERE c.article_key = t.article_key AND c.rank_no > 0 AND c.chosen = TRUE
                                     AND c.identical = TRUE) AS twin
                    FROM cluster.fact_trace t
                    WHERE t.rank_no = 0 AND t.occurred_at >= ? AND t.occurred_at < ?) x
                GROUP BY b
                """.formatted(bucketOf("t.occurred_at", size)), rs -> {
            Instant at = start(rs.getLong("b"), size);
            long cosN = rs.getLong("cos_n");
            if (cosN > 0) {
                put(out, "similarity_within", at, Agg.ratio(rs.getDouble("cos_sum"), cosN));
            }
            put(out, "borderline_share", at, Agg.ratio(rs.getLong("borderline"), rs.getLong("assigns")));
            long msN = rs.getLong("ms_n");
            if (msN > 0) {
                put(out, "decision_time", at, Agg.ratio(rs.getLong("ms_sum"), msN));
            }
        }, Rates.ts(from), Rates.ts(to));

        jdbc.query("""
                SELECT b, SUM(cosine) AS s, COUNT(*) AS n FROM (
                    SELECT %s AS b, r.cosine FROM cluster.fact_trace r
                    WHERE r.rank_no = 1 AND r.chosen = FALSE AND r.cosine IS NOT NULL
                      AND r.occurred_at >= ? AND r.occurred_at < ?
                      AND EXISTS (SELECT 1 FROM cluster.fact_trace d
                                  WHERE d.article_key = r.article_key AND d.rank_no = 0
                                    AND d.assign_match = FALSE AND d.hold_match = FALSE)) x
                GROUP BY b
                """.formatted(bucketOf("r.occurred_at", size)), rs -> {
            put(out, "similarity_between", start(rs.getLong("b"), size), Agg.ratio(rs.getDouble("s"), rs.getLong("n")));
        }, Rates.ts(from), Rates.ts(to));

        Map<Instant, Long> blanks = new HashMap<>();
        Map<Instant, Long> untitled = new HashMap<>();
        jdbc.query("""
                SELECT b, COUNT(*) AS n, COUNT(DISTINCT publisher_code) AS sources, SUM(no_photo) AS no_photo,
                       SUM(no_headline) AS no_headline, SUM(words) AS words, SUM(1 - no_headline) AS titled,
                       SUM(blank) AS blank
                FROM (
                    SELECT %s AS b, a.publisher_code,
                           CASE WHEN fa.image_url IS NULL OR TRIM(fa.image_url) = '' THEN 1 ELSE 0 END AS no_photo,
                           CASE WHEN fa.headline IS NULL OR TRIM(fa.headline) = '' THEN 1 ELSE 0 END AS no_headline,
                           CASE WHEN fa.headline IS NULL OR TRIM(fa.headline) = '' THEN 0
                                ELSE LENGTH(REGEXP_REPLACE(TRIM(fa.headline), '\\s+', ' '))
                                     - LENGTH(REPLACE(REGEXP_REPLACE(TRIM(fa.headline), '\\s+', ' '), ' ', '')) + 1
                           END AS words,
                           CASE WHEN f.article_key IS NOT NULL AND TRIM(f.normalized_headline) = '' THEN 1 ELSE 0 END AS blank
                    FROM ingest.dim_article a
                    LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                    LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                    WHERE a.inserted_at >= ? AND a.inserted_at < ?) x
                GROUP BY b
                """.formatted(bucketOf("a.inserted_at", size)), rs -> {
            Instant at = start(rs.getLong("b"), size);
            long collected = rs.getLong("n");
            long sources = rs.getLong("sources");
            put(out, "articles_collected", at, Agg.count(collected));
            put(out, "active_sources", at, Agg.count(sources));
            put(out, "articles_per_source", at, Agg.ratio(collected, sources));
            put(out, "missing_photos", at, Agg.ratio(rs.getLong("no_photo"), collected));
            long titled = rs.getLong("titled");
            if (titled > 0) {
                put(out, "headline_words", at, Agg.ratio(rs.getLong("words"), titled));
            }
            blanks.put(at, rs.getLong("blank"));
            untitled.put(at, rs.getLong("no_headline"));
        }, Rates.ts(from), Rates.ts(to));

        Map<Instant, Long> totals = new HashMap<>();
        out.getOrDefault("articles_collected", Map.of()).forEach((at, agg) -> totals.put(at, agg.value().longValue()));
        jdbc.query("""
                SELECT b, MAX(n) AS top FROM (
                    SELECT b, publisher_code, COUNT(*) AS n FROM (
                        SELECT %s AS b, publisher_code FROM ingest.dim_article
                        WHERE inserted_at >= ? AND inserted_at < ?) x
                    GROUP BY b, publisher_code) y
                GROUP BY b
                """.formatted(bucketOf("inserted_at", size)), rs -> {
            Instant at = start(rs.getLong("b"), size);
            put(out, "top_source_share", at, Agg.ratio(rs.getLong("top"), totals.getOrDefault(at, 0L)));
        }, Rates.ts(from), Rates.ts(to));

        Map<Instant, long[]> collection = new HashMap<>();
        jdbc.query("""
                SELECT b, SUM(rejects) AS rejects, SUM(seen) AS seen FROM (
                    SELECT %s AS b, COALESCE(reject_count, 0) AS rejects,
                           COALESCE(updated_count, 0) + COALESCE(unchanged_count, 0) + COALESCE(reject_count, 0) AS seen
                    FROM ingest.fact_ingestion_run
                    WHERE finished_at >= ? AND finished_at < ?) x
                GROUP BY b
                """.formatted(bucketOf("finished_at", size)), rs -> {
            collection.put(start(rs.getLong("b"), size), new long[] {rs.getLong("rejects"), rs.getLong("seen")});
        }, Rates.ts(from), Rates.ts(to));
        collection.forEach((at, row) -> {
            if (row[1] > 0) {
                put(out, "missing_headlines", at, Agg.ratio(row[0] + untitled.getOrDefault(at, 0L), row[1]));
            }
        });

        jdbc.query("""
                SELECT b, SUM(articles_seen) AS seen FROM (
                    SELECT %s AS b, articles_seen FROM cluster.fact_run WHERE started_at >= ? AND started_at < ?) x
                GROUP BY b
                """.formatted(bucketOf("started_at", size)), rs -> {
            Instant at = start(rs.getLong("b"), size);
            long seen = rs.getLong("seen");
            if (seen > 0) {
                long failures = purges.getOrDefault(at, 0L) + blanks.getOrDefault(at, 0L);
                put(out, "processing_failures", at, Agg.ratio(Math.min(failures, seen), seen));
            }
        }, Rates.ts(from), Rates.ts(to));

        Map<Instant, List<Cohort>> cohorts = new HashMap<>();
        for (Cohort cohort : cohorts(from, to)) {
            cohorts.computeIfAbsent(floor(cohort.createdAt(), bucket), ignored -> new ArrayList<>()).add(cohort);
        }
        cohorts.forEach((at, groups) -> {
            long single = 0;
            long sizeSum = 0;
            long multi = 0;
            int largest = 0;
            List<Integer> sizes = new ArrayList<>();
            for (Cohort cohort : groups) {
                single += cohort.size() == 1 ? 1 : 0;
                sizeSum += cohort.size();
                multi += cohort.publishers() > 1 ? 1 : 0;
                largest = Math.max(largest, cohort.size());
                sizes.add(cohort.size());
            }
            long n = groups.size();
            put(out, "single_article_share", at, Agg.ratio(single, n));
            put(out, "average_story_size", at, Agg.ratio(sizeSum, n));
            put(out, "median_story_size", at, new Agg(median(sizes), null, n));
            put(out, "largest_story", at, new Agg((double) largest, null, n));
            put(out, "multi_source_share", at, Agg.ratio(multi, n));
        });
        return out;
    }

    /** Groups opened by CREATE in [from, to), each with the joins it received within 48 hours. */
    List<Cohort> cohorts(Instant from, Instant to) {
        Map<Long, Instant> created = new HashMap<>();
        Map<Long, Set<String>> publishers = new HashMap<>();
        Map<Long, Integer> sizes = new HashMap<>();
        jdbc.query("""
                SELECT c.event_key, c.occurred_at, a.publisher_code
                FROM cluster.fact_audit c
                LEFT JOIN ingest.dim_article a ON a.article_key = c.article_key
                WHERE c.actor = 'cluster' AND c.action = 'CREATE' AND c.event_key IS NOT NULL
                  AND c.occurred_at >= ? AND c.occurred_at < ?
                """, rs -> {
            long event = rs.getLong("event_key");
            if (created.putIfAbsent(event, Rates.instant(rs, "occurred_at")) == null) {
                sizes.put(event, 1);
                Set<String> codes = new HashSet<>();
                if (rs.getString("publisher_code") != null) {
                    codes.add(rs.getString("publisher_code"));
                }
                publishers.put(event, codes);
            }
        }, Rates.ts(from), Rates.ts(to));
        if (created.isEmpty()) {
            return List.of();
        }
        jdbc.query("""
                SELECT c.event_key, j.occurred_at AS joined_at, a.publisher_code
                FROM cluster.fact_audit c
                JOIN cluster.fact_audit j
                  ON j.event_key = c.event_key AND j.actor = 'cluster' AND j.action IN ('ASSIGN', 'DEDUPE')
                LEFT JOIN ingest.dim_article a ON a.article_key = j.article_key
                WHERE c.actor = 'cluster' AND c.action = 'CREATE' AND c.occurred_at >= ? AND c.occurred_at < ?
                """, rs -> {
            long event = rs.getLong("event_key");
            Instant opened = created.get(event);
            Instant joined = Rates.instant(rs, "joined_at");
            if (opened == null || joined == null || joined.isBefore(opened) || !joined.isBefore(opened.plus(COHORT))) {
                return;
            }
            sizes.merge(event, 1, Integer::sum);
            if (rs.getString("publisher_code") != null) {
                publishers.get(event).add(rs.getString("publisher_code"));
            }
        }, Rates.ts(from), Rates.ts(to));
        List<Cohort> out = new ArrayList<>(created.size());
        created.forEach((event, at) -> out.add(new Cohort(event, at, sizes.get(event), publishers.get(event).size())));
        return out;
    }

    /** Collected articles per news source in [from, to). */
    Map<String, Long> publisherCounts(Instant from, Instant to) {
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("""
                SELECT publisher_code, COUNT(*) AS n FROM ingest.dim_article
                WHERE inserted_at >= ? AND inserted_at < ?
                GROUP BY publisher_code
                """, rs -> {
            counts.put(rs.getString("publisher_code"), rs.getLong("n"));
        }, Rates.ts(from), Rates.ts(to));
        return counts;
    }

    /** Collected articles per bucket and news source in [from, to). */
    Map<Instant, Map<String, Long>> publisherCountsByBucket(Instant from, Instant to, String bucket) {
        long size = seconds(bucket);
        Map<Instant, Map<String, Long>> counts = new HashMap<>();
        jdbc.query("""
                SELECT b, publisher_code, COUNT(*) AS n FROM (
                    SELECT %s AS b, publisher_code FROM ingest.dim_article WHERE inserted_at >= ? AND inserted_at < ?) x
                GROUP BY b, publisher_code
                """.formatted(bucketOf("inserted_at", size)), rs -> {
            counts.computeIfAbsent(start(rs.getLong("b"), size), ignored -> new HashMap<>())
                    .put(rs.getString("publisher_code"), rs.getLong("n"));
        }, Rates.ts(from), Rates.ts(to));
        return counts;
    }

    /** Content tokens of headlines collected in [from, to), with when each was collected. */
    List<TokenRow> tokens(Instant from, Instant to) {
        return jdbc.query("""
                SELECT a.inserted_at, f.content_tokens
                FROM ingest.dim_article a
                JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                WHERE a.inserted_at >= ? AND a.inserted_at < ?
                """, (rs, row) -> new TokenRow(Rates.instant(rs, "inserted_at"),
                StoryMembers.words(rs.getString("content_tokens"))), Rates.ts(from), Rates.ts(to));
    }

    record TokenRow(Instant at, Set<String> tokens) {
    }

    /** Writes points; a point whose bucket ended before monitoring began is marked backfilled. */
    void upsert(String bucket, Map<String, Map<Instant, Agg>> points, String version, Instant computedAt, Instant began) {
        List<Object[]> rows = new ArrayList<>();
        Duration step = Duration.ofSeconds(seconds(bucket));
        points.forEach((code, byBucket) -> byBucket.forEach((at, agg) -> rows.add(new Object[] {
                code, bucket, Rates.ts(at), Rates.finite(agg.value()), Rates.finite(agg.numerator()), agg.sample(),
                version, Rates.ts(computedAt), at.plus(step).isBefore(began)})));
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                MERGE INTO cluster.fact_monitor_point (
                    metric_code, bucket_size, bucket_start, point_value, numerator, sample_size, algorithm_version,
                    computed_at, backfilled)
                KEY (metric_code, bucket_size, bucket_start)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows);
    }

    /** Stored points by metric for buckets starting in [from, to), oldest first. */
    Map<String, TreeMap<Instant, Stored>> points(String bucket, Instant from, Instant to) {
        Map<String, TreeMap<Instant, Stored>> out = new HashMap<>();
        jdbc.query("""
                SELECT metric_code, bucket_start, point_value, numerator, sample_size, backfilled
                FROM cluster.fact_monitor_point
                WHERE bucket_size = ? AND bucket_start >= ? AND bucket_start < ?
                """, rs -> {
            Instant at = Rates.instant(rs, "bucket_start");
            out.computeIfAbsent(rs.getString("metric_code"), ignored -> new TreeMap<>()).put(at, new Stored(
                    at, Rates.nullableDouble(rs, "point_value"), Rates.nullableDouble(rs, "numerator"),
                    Rates.nullableLong(rs, "sample_size"), rs.getBoolean("backfilled")));
        }, bucket, Rates.ts(from), Rates.ts(to));
        return out;
    }

    /** Distinct daily buckets with any stored point in [from, to). */
    long observationDays(Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            return 0;
        }
        Long count = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT bucket_start) FROM cluster.fact_monitor_point
                WHERE bucket_size = ? AND bucket_start >= ? AND bucket_start < ?
                """, Long.class, DAY, Rates.ts(from), Rates.ts(to));
        return count == null ? 0 : count;
    }

    /** The first bucket with any stored point, or null. */
    Instant historyStart() {
        return jdbc.query("SELECT MIN(bucket_start) AS first_at FROM cluster.fact_monitor_point",
                rs -> rs.next() ? Rates.instant(rs, "first_at") : null);
    }

    boolean hasPoints() {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (SELECT 1 FROM cluster.fact_monitor_point FETCH FIRST 1 ROWS ONLY) x", Long.class);
        return count != null && count > 0;
    }

    /** The earliest timestamped row monitoring can measure, or null on an empty database. */
    Instant earliestActivity() {
        Instant decided = jdbc.query("SELECT MIN(occurred_at) AS first_at FROM cluster.fact_audit WHERE actor = 'cluster'",
                rs -> rs.next() ? Rates.instant(rs, "first_at") : null);
        Instant collected = jdbc.query("SELECT MIN(inserted_at) AS first_at FROM ingest.dim_article",
                rs -> rs.next() ? Rates.instant(rs, "first_at") : null);
        if (decided == null) {
            return collected;
        }
        return collected == null || decided.isBefore(collected) ? decided : collected;
    }

    /** The first automatic decision, which starts grouping history. */
    Instant firstDecision() {
        return jdbc.query("""
                SELECT MIN(occurred_at) AS first_at FROM cluster.fact_audit
                WHERE actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'REVIEW')
                """, rs -> rs.next() ? Rates.instant(rs, "first_at") : null);
    }

    long decisions(Instant from, Instant to) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'REVIEW')
                  AND occurred_at >= ? AND occurred_at < ?
                """, Long.class, Rates.ts(from), Rates.ts(to));
        return count == null ? 0 : count;
    }

    static Double median(List<Integer> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return (double) sorted.get(middle);
        }
        return (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
    }

    private static String bucketOf(String column, long size) {
        return "CAST(FLOOR(EXTRACT(EPOCH FROM " + column + ") / " + size + ") AS BIGINT)";
    }

    private static Instant start(long bucket, long size) {
        return Instant.ofEpochSecond(bucket * size);
    }

    private static void put(Map<String, Map<Instant, Agg>> out, String code, Instant at, Agg agg) {
        out.computeIfAbsent(code, ignored -> new HashMap<>()).put(at, agg);
    }
}
