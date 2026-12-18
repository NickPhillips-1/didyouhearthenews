package com.newsrater.management;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every monitored measurement on Algorithm performance, in display order, with how its window value
 * is formed (docs/management.md, Algorithm performance). A metric whose data does not exist carries
 * the reason instead of a number.
 */
final class MetricCatalog {

    /** How the current and baseline values of a metric are formed from bucket points. */
    enum Kind {
        /** Sum of bucket counts; the baseline is the same-weekday median over the baseline days. */
        COUNT,
        /** Pooled: sum of numerators over sum of samples. */
        POOLED,
        /** Largest bucket value. */
        MAX,
        /** The newest observation; the job records it each pass. */
        CURRENT,
        /** Recomputed over the whole window from timestamped rows (not additive across buckets). */
        WINDOW,
        /** The data does not exist. */
        MISSING
    }

    record Metric(String code, String category, String unit, Kind kind, String unavailableReason, boolean thresholded) {
        boolean available() {
            return kind != Kind.MISSING;
        }
    }

    static final List<Metric> INCOMING = List.of(
            metric("articles_collected", "INCOMING", "COUNT", Kind.COUNT),
            metric("articles_per_source", "INCOMING", "ARTICLES", Kind.WINDOW),
            metric("active_sources", "INCOMING", "COUNT", Kind.WINDOW),
            metric("top_source_share", "INCOMING", "RATIO", Kind.WINDOW),
            metric("source_mix_change", "INCOMING", "SCORE", Kind.WINDOW),
            metric("headline_words", "INCOMING", "WORDS", Kind.POOLED),
            missing("article_length", "INCOMING", "WORDS", "NOT_COLLECTED"),
            metric("vocabulary_change", "INCOMING", "RATIO", Kind.WINDOW),
            missing("topic_mix", "INCOMING", "SCORE", "NO_TOPICS"),
            missing("embedding_distribution", "INCOMING", "SCORE", "HASHING_EMBEDDER"),
            metric("missing_headlines", "INCOMING", "RATIO", Kind.POOLED),
            missing("missing_content", "INCOMING", "RATIO", "NOT_COLLECTED"),
            metric("missing_photos", "INCOMING", "RATIO", Kind.POOLED),
            metric("duplicate_articles", "INCOMING", "RATIO", Kind.POOLED));

    static final List<Metric> GROUPING = List.of(
            metric("started_new", "GROUPING", "COUNT", Kind.COUNT),
            metric("joined_existing", "GROUPING", "COUNT", Kind.COUNT),
            metric("held_for_review_share", "GROUPING", "RATIO", Kind.POOLED),
            thresholded("single_article_share", "GROUPING", "RATIO", Kind.POOLED),
            thresholded("average_story_size", "GROUPING", "ARTICLES", Kind.POOLED),
            metric("median_story_size", "GROUPING", "ARTICLES", Kind.WINDOW),
            metric("largest_story", "GROUPING", "ARTICLES", Kind.MAX),
            metric("multi_source_share", "GROUPING", "RATIO", Kind.POOLED),
            metric("similarity_within", "GROUPING", "SCORE", Kind.POOLED),
            metric("similarity_between", "GROUPING", "SCORE", Kind.POOLED),
            metric("moved_between", "GROUPING", "COUNT", Kind.COUNT),
            metric("borderline_share", "GROUPING", "RATIO", Kind.POOLED),
            missing("decision_confidence", "GROUPING", "SCORE", "NO_CONFIDENCE"),
            metric("possible_incorrect_merges", "GROUPING", "COUNT", Kind.CURRENT),
            metric("possible_missed_matches", "GROUPING", "COUNT", Kind.CURRENT),
            thresholded("processing_failures", "INFRASTRUCTURE", "RATIO", Kind.POOLED),
            metric("decision_time", "GROUPING", "MILLISECONDS", Kind.POOLED));

    /** Accuracy metrics that drift checks watch; their values come from the evaluation tables. */
    static final List<Metric> ACCURACY = List.of(
            thresholded("precision", "ACCURACY", "RATIO", Kind.WINDOW),
            thresholded("recall", "ACCURACY", "RATIO", Kind.WINDOW),
            thresholded("stories_corrected", "ACCURACY", "RATIO", Kind.WINDOW));

    /** Metrics written to {@code cluster.fact_monitor_point}. */
    static final List<String> STORED = List.of(
            "articles_collected", "articles_per_source", "active_sources", "top_source_share", "headline_words",
            "missing_headlines", "missing_photos", "duplicate_articles", "started_new", "joined_existing",
            "held_for_review_share", "single_article_share", "average_story_size", "median_story_size",
            "largest_story", "multi_source_share", "similarity_within", "similarity_between", "moved_between",
            "borderline_share", "possible_incorrect_merges", "possible_missed_matches", "processing_failures",
            "decision_time");

    /** Grouping-cohort metrics: a bucket is final 48 hours after it ends. */
    static final List<String> COHORT = List.of(
            "single_article_share", "average_story_size", "median_story_size", "largest_story", "multi_source_share");

    static final Map<String, Metric> BY_CODE = Stream.of(INCOMING, GROUPING, ACCURACY)
            .flatMap(List::stream)
            .collect(Collectors.toMap(Metric::code, Function.identity()));

    private MetricCatalog() {
    }

    static Metric metric(String code) {
        return BY_CODE.get(code);
    }

    private static Metric metric(String code, String category, String unit, Kind kind) {
        return new Metric(code, category, unit, kind, null, false);
    }

    private static Metric thresholded(String code, String category, String unit, Kind kind) {
        return new Metric(code, category, unit, kind, null, true);
    }

    private static Metric missing(String code, String category, String unit, String reason) {
        return new Metric(code, category, unit, Kind.MISSING, reason, false);
    }
}
