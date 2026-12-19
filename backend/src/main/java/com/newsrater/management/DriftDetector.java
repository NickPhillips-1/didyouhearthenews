package com.newsrater.management;

import com.newsrater.dto.ManagementFactorDto;
import com.newsrater.dto.ManagementRateDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Compares a window with its baseline and gives one status per watched metric: NORMAL, WORTH_CHECKING,
 * NEEDS_ATTENTION, or MORE_DATA_NEEDED (docs/management.md, Changes in performance). Thresholds and
 * windows are {@code news-rater.monitoring.*} properties. It only flags and explains; it never changes
 * grouping.
 */
@Component
class DriftDetector {

    static final List<String> WATCHED = List.of(
            "single_article_share", "average_story_size", "processing_failures", "precision", "recall",
            "stories_corrected");

    private final JdbcTemplate jdbc;
    private final MonitoringStore store;
    private final MonitoringSettings settings;
    private final EvaluationService evaluation;
    private final EvaluationSettings evaluationSettings;
    private final CorrectionStats corrections;

    DriftDetector(
            JdbcTemplate jdbc,
            MonitoringStore store,
            MonitoringSettings settings,
            EvaluationService evaluation,
            EvaluationSettings evaluationSettings,
            CorrectionStats corrections) {
        this.jdbc = jdbc;
        this.store = store;
        this.settings = settings;
        this.evaluation = evaluation;
        this.evaluationSettings = evaluationSettings;
        this.corrections = corrections;
    }

    /**
     * One metric over the window and its baseline. recentDays holds the value of each of the last
     * {@code sustained-window} complete days (null where a day has no data), oldest first.
     */
    record Reading(
            String code,
            Double current,
            Double currentNumerator,
            Long currentSample,
            Double baseline,
            Double baselineNumerator,
            Long baselineSample,
            List<Double> recentDays,
            boolean enoughData) {
    }

    record Windows(Instant from, Instant to, Instant baselineFrom, Instant baselineTo, String bucket) {
        long days() {
            return Math.max(1, Duration.between(from, to).toHours() / 24);
        }

        long baselineDays() {
            return Math.max(1, Duration.between(baselineFrom, baselineTo).toHours() / 24);
        }
    }

    static String status(Reading reading, MonitoringSettings settings) {
        return status(reading, settings, true);
    }

    /**
     * Same rules as {@link #status(Reading, MonitoringSettings)}. When the requested baseline was only
     * partly measured, a metric that needs that baseline is "More data needed" and is never "Working
     * normally", even if the numbers that do exist sit inside the threshold.
     */
    static String status(Reading reading, MonitoringSettings settings, boolean baselineComplete) {
        if (needsBaseline(reading.code()) && !baselineComplete) {
            return "MORE_DATA_NEEDED";
        }
        if (!reading.enoughData() || reading.current() == null) {
            return "MORE_DATA_NEEDED";
        }
        if (needsBaseline(reading.code()) && reading.baseline() == null) {
            return "MORE_DATA_NEEDED";
        }
        if (!crosses(reading.code(), reading.current(), reading.baseline(), reading.currentSample(), settings.getDrift())) {
            return "NORMAL";
        }
        int window = Math.max(1, settings.getSustainedWindow());
        List<Double> days = reading.recentDays();
        int crossing = 0;
        for (int i = Math.max(0, days.size() - window); i < days.size(); i++) {
            Double day = days.get(i);
            if (day != null && crosses(reading.code(), day, reading.baseline(), null, settings.getDrift())) {
                crossing++;
            }
        }
        return crossing >= settings.getSustainedDays() ? "NEEDS_ATTENTION" : "WORTH_CHECKING";
    }

    static boolean crosses(String code, Double current, Double baseline, Long currentSample, MonitoringSettings.Drift drift) {
        if (current == null) {
            return false;
        }
        return switch (code) {
            case "single_article_share" -> baseline != null && current - baseline >= drift.getSingleArticleSharePoints() / 100.0;
            case "average_story_size" -> baseline != null && baseline > 0
                    && (baseline - current) / baseline >= drift.getAverageSizeDrop();
            case "processing_failures" -> current > drift.getProcessingFailureRate();
            case "precision" -> baseline != null && baseline - current >= drift.getPrecisionDropPoints() / 100.0;
            case "recall" -> baseline != null && baseline - current >= drift.getRecallDropPoints() / 100.0;
            case "stories_corrected" -> baseline != null && current > baseline
                    && current >= drift.getCorrectionRateMultiplier() * baseline
                    && (currentSample == null || currentSample >= drift.getCorrectionMinStories());
            default -> false;
        };
    }

    private static boolean needsBaseline(String code) {
        return !"processing_failures".equals(code);
    }

    /** Days of the requested baseline that actually have a measurement. Zero when none do. */
    private long measuredBaselineDays(Windows windows) {
        return coverage(windows).measuredDays();
    }

    /** Readings for every watched metric over the given windows. */
    Map<String, Reading> readings(Windows windows) {
        Map<String, Reading> out = new LinkedHashMap<>();
        boolean history = enoughHistory(windows.to());
        long minDecisions = (long) settings.getMinDailyDecisions();
        boolean busy = store.decisions(windows.from(), windows.to()) >= minDecisions * windows.days()
                && store.decisions(windows.baselineFrom(), windows.baselineTo()) >= minDecisions * windows.baselineDays();
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> current = store.points(
                windows.bucket(), MonitoringStore.floor(windows.from(), windows.bucket()), windows.to());
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> baseline = store.points(
                MonitoringStore.DAY, MonitoringStore.floor(windows.baselineFrom(), MonitoringStore.DAY), windows.baselineTo());
        Instant today = MonitoringStore.floor(windows.to(), MonitoringStore.DAY);
        int window = Math.max(1, settings.getSustainedWindow());
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> recent = store.points(
                MonitoringStore.DAY, today.minus(Duration.ofDays(window)), today);
        for (String code : List.of("single_article_share", "average_story_size", "processing_failures")) {
            Pooled now = pooled(current.get(code));
            Pooled before = pooled(baseline.get(code));
            List<Double> days = new ArrayList<>();
            for (int i = window; i >= 1; i--) {
                MonitoringStore.Stored day = recent.getOrDefault(code, new TreeMap<>()).get(today.minus(Duration.ofDays(i)));
                days.add(day == null ? null : day.value());
            }
            boolean enough;
            if ("processing_failures".equals(code)) {
                enough = history && now.sample >= minDecisions * windows.days();
            } else {
                enough = history && busy
                        && now.sample >= settings.getMinCohortStories() && before.sample >= settings.getMinCohortStories();
            }
            out.put(code, new Reading(code, now.value(), now.numerator, now.sample, before.value(), before.numerator,
                    before.sample, days, enough));
        }

        int minimum = evaluationSettings.getMinReviews();
        EvaluationEstimator.Estimates nowAccuracy = EvaluationEstimator.estimate(
                evaluation.representativeAnswers(windows.from(), windows.to()), minimum);
        EvaluationEstimator.Estimates beforeAccuracy = EvaluationEstimator.estimate(
                evaluation.representativeAnswers(windows.baselineFrom(), windows.baselineTo()), minimum);
        out.put("precision", new Reading("precision", nowAccuracy.precision().value(),
                (double) nowAccuracy.precision().numerator(), nowAccuracy.precision().denominator(),
                beforeAccuracy.precision().value(), (double) beforeAccuracy.precision().numerator(),
                beforeAccuracy.precision().denominator(), List.of(),
                nowAccuracy.precision().enoughData() && beforeAccuracy.precision().enoughData()));
        out.put("recall", new Reading("recall", nowAccuracy.recall().value(),
                (double) nowAccuracy.recall().numerator(), nowAccuracy.recall().denominator(),
                beforeAccuracy.recall().value(), (double) beforeAccuracy.recall().numerator(),
                beforeAccuracy.recall().denominator(), List.of(),
                nowAccuracy.recall().enoughData() && beforeAccuracy.recall().enoughData()));

        ManagementRateDto corrected = corrections.storiesCorrected(windows.from(), windows.to());
        ManagementRateDto correctedBefore = corrections.storiesCorrected(windows.baselineFrom(), windows.baselineTo());
        List<Double> correctedDays = new ArrayList<>();
        for (int i = window; i >= 1; i--) {
            Instant start = today.minus(Duration.ofDays(i));
            correctedDays.add(corrections.storiesCorrected(start, start.plus(Duration.ofDays(1))).ratio());
        }
        out.put("stories_corrected", new Reading("stories_corrected", corrected.ratio(), (double) corrected.numerator(),
                corrected.denominator(), correctedBefore.ratio(), (double) correctedBefore.numerator(),
                correctedBefore.denominator(), correctedDays,
                corrected.denominator() >= settings.getDrift().getCorrectionMinStories() && correctedBefore.denominator() > 0));
        return out;
    }

    /** Whether the requested baseline window was actually measured. */
    BaselineCoverage.Result coverage(Windows windows) {
        long observations = store.observationDays(windows.baselineFrom(), windows.baselineTo());
        return BaselineCoverage.cover(
                BaselineCoverage.ROLLING,
                windows.baselineFrom(),
                windows.baselineTo(),
                store.historyStart(),
                observations,
                BaselineCoverage.NONE,
                null);
    }

    boolean enoughHistory(Instant to) {
        Instant first = store.firstDecision();
        return first != null && !first.plus(Duration.ofDays(settings.getMinHistoryDays())).isAfter(to);
    }

    /** Possible contributing factors for a change between the window and its baseline. */
    List<ManagementFactorDto> factors(Windows windows, String code) {
        List<ManagementFactorDto> factors = new ArrayList<>();
        Map<String, Long> now = store.publisherCounts(windows.from(), windows.to());
        Map<String, Long> before = store.publisherCounts(windows.baselineFrom(), windows.baselineTo());
        long nowTotal = now.values().stream().mapToLong(Long::longValue).sum();
        long beforeTotal = before.values().stream().mapToLong(Long::longValue).sum();
        MonitoringSettings.Drift drift = settings.getDrift();
        long measuredBaselineDays = measuredBaselineDays(windows);
        if (beforeTotal > 0 && measuredBaselineDays > 0) {
            double perDayNow = (double) nowTotal / windows.days();
            double perDayBefore = (double) beforeTotal / measuredBaselineDays;
            if (perDayBefore > 0 && Math.abs(perDayNow / perDayBefore - 1) >= drift.getFactorVolumeChange()) {
                factors.add(new ManagementFactorDto("VOLUME_CHANGED", null, nowTotal, null));
            }
            Double mix = totalVariation(now, before);
            if (mix != null && mix >= drift.getFactorSourceMix()) {
                factors.add(new ManagementFactorDto("SOURCE_MIX_CHANGED", null, null, null));
            }
        }
        Map<String, String> names = publisherNames();
        long minimum = drift.getFactorSourceMinArticles();
        for (Map.Entry<String, Long> entry : before.entrySet()) {
            if (entry.getValue() >= minimum && now.getOrDefault(entry.getKey(), 0L) == 0) {
                factors.add(new ManagementFactorDto("SOURCE_STOPPED", names.getOrDefault(entry.getKey(), entry.getKey()),
                        entry.getValue(), null));
            }
        }
        if (beforeTotal > 0) {
            for (Map.Entry<String, Long> entry : now.entrySet()) {
                if (entry.getValue() >= minimum && !before.containsKey(entry.getKey())) {
                    factors.add(new ManagementFactorDto("SOURCE_STARTED", names.getOrDefault(entry.getKey(), entry.getKey()),
                            entry.getValue(), null));
                }
            }
        }
        Long failed = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED' AND finished_at >= ? AND finished_at < ?
                """, Long.class, Rates.ts(windows.from()), Rates.ts(windows.to()));
        if (failed != null && failed > 0) {
            factors.add(new ManagementFactorDto("COLLECTION_FAILURES", null, failed, null));
        }
        VersionChange change = versionChange(windows.from(), windows.to());
        if (change != null) {
            factors.add(new ManagementFactorDto("VERSION_CHANGED", change.after(), null, Rates.iso(change.at())));
        }
        Double vocabulary = vocabularyChange(windows);
        if (vocabulary != null && vocabulary >= drift.getFactorVocabulary()) {
            factors.add(new ManagementFactorDto("VOCABULARY_CHANGED", null, null, null));
        }
        if ("precision".equals(code) || "recall".equals(code) || "stories_corrected".equals(code)) {
            long reviewsNow = corrections.reviewVerdicts(windows.from(), windows.to())
                    + evaluation.representativeAnswers(windows.from(), windows.to()).size();
            long reviewsBefore = corrections.reviewVerdicts(windows.baselineFrom(), windows.baselineTo())
                    + evaluation.representativeAnswers(windows.baselineFrom(), windows.baselineTo()).size();
            long reviewDays = measuredBaselineDays(windows);
            double perDayNow = (double) reviewsNow / windows.days();
            double perDayBefore = reviewDays > 0 ? (double) reviewsBefore / reviewDays : 0;
            if (perDayBefore > 0 && perDayNow < perDayBefore / 2) {
                factors.add(new ManagementFactorDto("FEWER_REVIEWS", null, reviewsNow, null));
            }
        }
        return factors;
    }

    record VersionChange(String before, String after, Instant at) {
    }

    /** The newest algorithm version first seen in [from, to), with the one before it. */
    VersionChange versionChange(Instant from, Instant to) {
        List<Object[]> versions = jdbc.query("""
                SELECT version_id, first_seen_at FROM cluster.dim_algorithm_version ORDER BY first_seen_at, version_key
                """, (rs, row) -> new Object[] {rs.getString("version_id"), Rates.instant(rs, "first_seen_at")});
        VersionChange change = null;
        for (int i = 1; i < versions.size(); i++) {
            Instant at = (Instant) versions.get(i)[1];
            if (at != null && !at.isBefore(from) && at.isBefore(to)) {
                change = new VersionChange((String) versions.get(i - 1)[0], (String) versions.get(i)[0], at);
            }
        }
        return change;
    }

    /** Share of content tokens in the window's headlines that never appear in the baseline's. */
    Double vocabularyChange(Windows windows) {
        Set<String> known = new HashSet<>();
        for (MonitoringStore.TokenRow row : store.tokens(windows.baselineFrom(), windows.baselineTo())) {
            known.addAll(row.tokens());
        }
        if (known.isEmpty()) {
            return null;
        }
        long total = 0;
        long fresh = 0;
        for (MonitoringStore.TokenRow row : store.tokens(windows.from(), windows.to())) {
            for (String token : row.tokens()) {
                total++;
                if (!known.contains(token)) {
                    fresh++;
                }
            }
        }
        return Rates.ratio(fresh, total);
    }

    /** Total variation distance between two news source mixes: 0 is the same mix, 1 is no overlap. */
    static Double totalVariation(Map<String, Long> left, Map<String, Long> right) {
        double leftTotal = left.values().stream().mapToLong(Long::longValue).sum();
        double rightTotal = right.values().stream().mapToLong(Long::longValue).sum();
        if (leftTotal <= 0 || rightTotal <= 0) {
            return null;
        }
        Set<String> keys = new HashSet<>(left.keySet());
        keys.addAll(right.keySet());
        double sum = 0;
        for (String key : keys) {
            sum += Math.abs(left.getOrDefault(key, 0L) / leftTotal - right.getOrDefault(key, 0L) / rightTotal);
        }
        return Rates.finite(sum / 2);
    }

    private Map<String, String> publisherNames() {
        Map<String, String> names = new LinkedHashMap<>();
        jdbc.query("SELECT publisher_code, name FROM ingest.dim_publisher WHERE is_current = TRUE", rs -> {
            names.put(rs.getString(1), rs.getString(2));
        });
        return names;
    }

    private static Pooled pooled(TreeMap<Instant, MonitoringStore.Stored> points) {
        Pooled pooled = new Pooled();
        if (points == null) {
            return pooled;
        }
        for (MonitoringStore.Stored point : points.values()) {
            if (point.numerator() != null && point.sample() != null && point.sample() > 0) {
                pooled.numerator += point.numerator();
                pooled.sample += point.sample();
            }
        }
        return pooled;
    }

    private static final class Pooled {
        double numerator;
        long sample;

        Double value() {
            return Rates.ratio(numerator, sample);
        }
    }
}
