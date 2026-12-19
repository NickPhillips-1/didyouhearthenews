package com.newsrater.management;

import com.newsrater.dto.ManagementAccuracyDto;
import com.newsrater.dto.ManagementAlertDto;
import com.newsrater.dto.ManagementBaselineDto;
import com.newsrater.dto.ManagementEstimateDto;
import com.newsrater.dto.ManagementEvaluationPairDto;
import com.newsrater.dto.ManagementGroupingSummaryDto;
import com.newsrater.dto.ManagementMetricDto;
import com.newsrater.dto.ManagementPerformanceDto;
import com.newsrater.dto.ManagementSizeBinDto;
import com.newsrater.dto.ManagementTargetsDto;
import com.newsrater.dto.ManagementPointDetailDto;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementStoryRowDto;
import com.newsrater.dto.ManagementThresholdDto;
import com.newsrater.dto.ManagementVersionComparisonDto;
import com.newsrater.dto.ManagementVersionDto;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * The Algorithm performance page. Every chart line is read from stored measurements rather than
 * recomputed per request, and the three kinds of measurement stay apart: changes in incoming articles,
 * changes in grouping behaviour, and verified accuracy from human answers only.
 *
 * <p>A measurement this application cannot make is returned as unavailable with its reason and no
 * numbers. A measurement with too little data behind it is "More data needed", never zero.
 */
@Service
public class ManagementPerformanceService {

    /** A custom range cannot be longer than this. */
    private static final int MAX_RANGE_DAYS = 90;

    private static final int POINT_PAGE = 25;

    private final MonitoringStore store;
    private final DriftDetector drift;
    private final MonitoringSettings settings;
    private final EvaluationSettings evaluationSettings;
    private final EvaluationService evaluations;
    private final EvaluationStore evaluationStore;
    private final AlgorithmVersionRegistry versions;
    private final AlertStore alerts;
    private final CorrectionStats corrections;
    private final ManagementIndex index;

    public ManagementPerformanceService(
            MonitoringStore store,
            DriftDetector drift,
            MonitoringSettings settings,
            EvaluationSettings evaluationSettings,
            EvaluationService evaluations,
            EvaluationStore evaluationStore,
            AlgorithmVersionRegistry versions,
            AlertStore alerts,
            CorrectionStats corrections,
            ManagementIndex index) {
        this.store = store;
        this.drift = drift;
        this.settings = settings;
        this.evaluationSettings = evaluationSettings;
        this.evaluations = evaluations;
        this.evaluationStore = evaluationStore;
        this.versions = versions;
        this.alerts = alerts;
        this.corrections = corrections;
        this.index = index;
    }

    /** Resolves 24h, 7d, 30d, 90d, all, or a custom from and to. A custom range over 90 days is refused. */
    DriftDetector.Windows windows(String code, String from, String to, Instant now) {
        return windows(code, from, to, now, BaselineCoverage.ROLLING);
    }

    /** Resolves the chart range and the requested baseline window. An unknown baseline is refused. */
    DriftDetector.Windows windows(String code, String from, String to, Instant now, String baselineMethod) {
        String selected = code == null || code.isBlank() ? "7d" : code.trim();
        Instant end;
        Instant start;
        String bucket;
        switch (selected) {
            case "24h" -> {
                end = MonitoringStore.floor(now, MonitoringStore.HOUR).plus(Duration.ofHours(1));
                start = end.minus(Duration.ofHours(24));
                bucket = MonitoringStore.HOUR;
            }
            case "7d", "30d", "90d" -> {
                int days = Integer.parseInt(selected.substring(0, selected.length() - 1));
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                start = end.minus(Duration.ofDays(days));
                bucket = MonitoringStore.DAY;
            }
            case "all" -> {
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                Instant first = store.historyStart();
                start = first == null ? end.minus(Duration.ofDays(1)) : MonitoringStore.floor(first, MonitoringStore.DAY);
                if (!start.isBefore(end)) {
                    start = end.minus(Duration.ofDays(1));
                }
                bucket = MonitoringStore.DAY;
            }
            case "custom" -> {
                if (from == null || from.isBlank() || to == null || to.isBlank()) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST, "A custom range needs a start and an end.");
                }
                try {
                    start = Instant.parse(from);
                    end = Instant.parse(to);
                } catch (DateTimeParseException ex) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A date could not be read.");
                }
                if (!start.isBefore(end)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start must come before the end.");
                }
                if (Duration.between(start, end).toDays() > MAX_RANGE_DAYS) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "A custom range covers at most " + MAX_RANGE_DAYS + " days.");
                }
                bucket = Duration.between(start, end).toHours() <= 48
                        ? MonitoringStore.HOUR : MonitoringStore.DAY;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        Instant[] baseline = baselineWindow(baselineMethod, start, end);
        return new DriftDetector.Windows(start, end, baseline[0], baseline[1], bucket);
    }

    /** The requested baseline, which may be shorter than the chart window or empty when it cannot be formed. */
    private Instant[] baselineWindow(String method, Instant start, Instant end) {
        return switch (method) {
            case BaselineCoverage.PREVIOUS -> {
                Duration length = Duration.between(start, end);
                if (length.isZero() || length.isNegative()) {
                    length = Duration.ofDays(1);
                }
                yield new Instant[] {start.minus(length), start};
            }
            case BaselineCoverage.VERSION -> versionWindow(start);
            case BaselineCoverage.BENCHMARK -> new Instant[] {start, start};
            default -> new Instant[] {start.minus(Duration.ofDays(settings.getBaselineDays())), start};
        };
    }

    /** The previous algorithm version's time on the clock, or an empty window when there is no previous one. */
    private Instant[] versionWindow(Instant start) {
        List<AlgorithmVersionRegistry.Row> history = versions.history();
        if (history.size() < 2
                || history.get(1).firstSeenAt() == null
                || history.get(0).firstSeenAt() == null
                || !history.get(1).firstSeenAt().isBefore(history.get(0).firstSeenAt())) {
            return new Instant[] {start, start};
        }
        return new Instant[] {history.get(1).firstSeenAt(), history.get(0).firstSeenAt()};
    }

    public ManagementPerformanceDto performance(String rangeCode, String from, String to, String dataset) {
        return performance(rangeCode, from, to, dataset, BaselineCoverage.ROLLING);
    }

    public ManagementPerformanceDto performance(
            String rangeCode, String from, String to, String dataset, String baselineMethod) {
        String method = BaselineCoverage.normalize(baselineMethod);
        if (method == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown baseline.");
        }
        Instant now = Instant.now();
        DriftDetector.Windows windows = windows(rangeCode, from, to, now, method);
        BaselineCoverage.Result measured = drift.coverage(windows);
        BaselineCoverage.Result noted = versionNote(windows);
        long observations = BaselineCoverage.BENCHMARK.equals(method)
                ? evaluationStore.benchmarkCount() : measured.observations();
        BaselineCoverage.Result coverage = BaselineCoverage.cover(
                method,
                windows.baselineFrom(),
                windows.baselineTo(),
                store.historyStart(),
                observations,
                noted.versionScope(),
                noted.versionId());
        Map<String, DriftDetector.Reading> readings = drift.readings(windows);
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> points =
                store.points(windows.bucket(), MonitoringStore.floor(windows.from(), windows.bucket()), windows.to());
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> baselinePoints =
                store.points(MonitoringStore.DAY,
                        MonitoringStore.floor(windows.baselineFrom(), MonitoringStore.DAY), windows.baselineTo());
        CohortCache cohorts = new CohortCache(store);
        List<ManagementMetricDto> incoming =
                metrics(MetricCatalog.INCOMING, windows, readings, points, baselinePoints, coverage.complete(), cohorts);
        List<ManagementMetricDto> grouping =
                metrics(MetricCatalog.GROUPING, windows, readings, points, baselinePoints, coverage.complete(), cohorts);
        List<ManagementMetricDto> accuracyMetrics =
                metrics(MetricCatalog.ACCURACY, windows, readings, points, baselinePoints, coverage.complete(), cohorts);
        String accuracyDataset = BaselineCoverage.BENCHMARK.equals(method) || EvaluationService.BENCHMARK.equals(dataset)
                ? EvaluationService.BENCHMARK : EvaluationService.ROLLING;
        ManagementAccuracyDto accuracy = evaluations.accuracy(
                accuracyDataset, windows.from(), windows.to(), windows.bucket());
        List<ManagementAlertDto> open = alerts(windows);
        List<ManagementMetricDto> all = new ArrayList<>(incoming);
        all.addAll(grouping);
        all.addAll(accuracyMetrics);
        List<ManagementSizeBinDto> sizeBins = StorySizeBins.of(cohorts.get(windows.from(), windows.to()));
        return new ManagementPerformanceDto(
                Rates.iso(windows.from()),
                Rates.iso(windows.to()),
                windows.bucket(),
                Rates.iso(windows.baselineFrom()),
                Rates.iso(windows.baselineTo()),
                status(all, open, coverage.complete()),
                Rates.iso(store.historyStart()),
                List.copyOf(incoming),
                List.copyOf(grouping),
                accuracy,
                open,
                versions.markers(windows.from(), windows.to()),
                versions.currentId(),
                baselineDto(coverage),
                targets(),
                sizeBins,
                List.copyOf(accuracyMetrics));
    }

    /** Which recorded version, if any, covers the whole baseline window. */
    private BaselineCoverage.Result versionNote(DriftDetector.Windows windows) {
        List<AlgorithmVersionRegistry.Row> oldest = new ArrayList<>(versions.history());
        Collections.reverse(oldest);
        List<BaselineCoverage.Span> spans = new ArrayList<>();
        Instant horizon = Instant.now().plus(Duration.ofDays(1));
        for (int i = 0; i < oldest.size(); i++) {
            AlgorithmVersionRegistry.Row row = oldest.get(i);
            Instant opened = row.firstSeenAt();
            Instant closed = i + 1 < oldest.size() && oldest.get(i + 1).firstSeenAt() != null
                    ? oldest.get(i + 1).firstSeenAt() : horizon;
            if (opened != null && closed != null) {
                spans.add(new BaselineCoverage.Span(row.versionId(), opened, closed));
            }
        }
        return BaselineCoverage.versionOf(spans, windows.baselineFrom(), windows.baselineTo());
    }

    private List<ManagementMetricDto> metrics(
            List<MetricCatalog.Metric> catalog,
            DriftDetector.Windows windows,
            Map<String, DriftDetector.Reading> readings,
            Map<String, TreeMap<Instant, MonitoringStore.Stored>> points,
            Map<String, TreeMap<Instant, MonitoringStore.Stored>> baseline,
            boolean baselineComplete,
            CohortCache cohorts) {
        List<ManagementMetricDto> metrics = new ArrayList<>(catalog.size());
        for (MetricCatalog.Metric metric : catalog) {
            metrics.add(metric(metric, windows, readings.get(metric.code()),
                    points.get(metric.code()), baseline.get(metric.code()), baselineComplete, cohorts));
        }
        return List.copyOf(metrics);
    }

    private ManagementMetricDto metric(
            MetricCatalog.Metric metric,
            DriftDetector.Windows windows,
            DriftDetector.Reading watched,
            TreeMap<Instant, MonitoringStore.Stored> series,
            TreeMap<Instant, MonitoringStore.Stored> baselineSeries,
            boolean baselineComplete,
            CohortCache cohorts) {
        if (!metric.available()) {
            return new ManagementMetricDto(
                    metric.code(), metric.category(), metric.unit(), false, metric.unavailableReason(),
                    null, null, null, null, null, null, null, null, "NOT_AVAILABLE", List.of());
        }
        Value current = watched != null
                ? new Value(watched.current(), watched.currentNumerator(), watched.currentSample())
                : value(metric, series, windows, windows.from(), windows.to(), cohorts);
        Value before = watched != null
                ? new Value(watched.baseline(), watched.baselineNumerator(), watched.baselineSample())
                : value(metric, baselineSeries, windows, windows.baselineFrom(), windows.baselineTo(), cohorts);
        Double change = current.value() == null || before.value() == null
                ? null : Rates.finite(current.value() - before.value());
        String status = watched != null
                ? DriftDetector.status(watched, settings, baselineComplete)
                : plainStatus(current, before, baselineComplete);
        return new ManagementMetricDto(
                metric.code(),
                metric.category(),
                metric.unit(),
                true,
                null,
                current.value(),
                current.numerator() == null ? null : Math.round(current.numerator()),
                current.sample(),
                before.value(),
                before.numerator() == null ? null : Math.round(before.numerator()),
                before.sample(),
                change,
                direction(change),
                status,
                points(series, metric));
    }

    /** A window value with the numerator and sample it was divided from. */
    private record Value(Double value, Double numerator, Long sample) {

        static final Value NONE = new Value(null, null, null);
    }

    /**
     * The value of one metric over one window, formed the way its kind says: counts add up, ratios and
     * averages pool their numerators over their samples, a largest takes the largest bucket, a current
     * observation takes the newest, and a window measurement is read over the whole window because it
     * does not add up across buckets.
     */
    private Value value(
            MetricCatalog.Metric metric,
            TreeMap<Instant, MonitoringStore.Stored> series,
            DriftDetector.Windows windows,
            Instant from,
            Instant to,
            CohortCache cohorts) {
        return switch (metric.kind()) {
            case COUNT -> {
                if (series == null || series.isEmpty()) {
                    yield Value.NONE;
                }
                double total = 0;
                for (MonitoringStore.Stored point : series.values()) {
                    total += point.value() == null ? 0 : point.value();
                }
                yield new Value(total, total, (long) series.size());
            }
            case POOLED -> {
                if (series == null || series.isEmpty()) {
                    yield Value.NONE;
                }
                double numerator = 0;
                long sample = 0;
                for (MonitoringStore.Stored point : series.values()) {
                    if (point.numerator() != null && point.sample() != null && point.sample() > 0) {
                        numerator += point.numerator();
                        sample += point.sample();
                    }
                }
                yield sample == 0 ? Value.NONE : new Value(Rates.ratio(numerator, sample), numerator, sample);
            }
            case MAX -> {
                if (series == null || series.isEmpty()) {
                    yield Value.NONE;
                }
                Double largest = null;
                long sample = 0;
                for (MonitoringStore.Stored point : series.values()) {
                    if (point.value() != null && (largest == null || point.value() > largest)) {
                        largest = point.value();
                    }
                    sample += point.sample() == null ? 0 : point.sample();
                }
                yield new Value(largest, null, sample == 0 ? null : sample);
            }
            case CURRENT -> {
                if (series == null || series.isEmpty()) {
                    yield Value.NONE;
                }
                MonitoringStore.Stored newest = series.lastEntry().getValue();
                yield new Value(newest.value(), newest.numerator(), newest.sample());
            }
            case WINDOW -> windowValue(metric.code(), windows, from, to, cohorts);
            case MISSING -> Value.NONE;
        };
    }

    /** Measurements read over the whole window from the rows themselves. */
    private Value windowValue(String code, DriftDetector.Windows windows, Instant from, Instant to, CohortCache cohorts) {
        switch (code) {
            case "active_sources", "articles_per_source", "top_source_share" -> {
                Map<String, Long> counts = store.publisherCounts(from, to);
                if (counts.isEmpty()) {
                    return Value.NONE;
                }
                long total = counts.values().stream().mapToLong(Long::longValue).sum();
                long sources = counts.size();
                long top = counts.values().stream().mapToLong(Long::longValue).max().orElse(0L);
                return switch (code) {
                    case "active_sources" -> new Value((double) sources, (double) sources, null);
                    case "articles_per_source" -> new Value(Rates.ratio(total, sources), (double) total, sources);
                    default -> new Value(Rates.ratio(top, total), (double) top, total);
                };
            }
            case "source_mix_change" -> {
                Double distance = DriftDetector.totalVariation(
                        store.publisherCounts(from, to),
                        store.publisherCounts(windows.baselineFrom(), windows.baselineTo()));
                return distance == null ? Value.NONE : new Value(distance, null, null);
            }
            case "vocabulary_change" -> {
                Double fresh = drift.vocabularyChange(new DriftDetector.Windows(
                        from, to, windows.baselineFrom(), windows.baselineTo(), windows.bucket()));
                return fresh == null ? Value.NONE : new Value(fresh, null, null);
            }
            case "median_story_size" -> {
                List<MonitoringStore.Cohort> groups = cohorts.get(from, to);
                if (groups.isEmpty()) {
                    return Value.NONE;
                }
                List<Integer> sizes = new ArrayList<>(groups.size());
                for (MonitoringStore.Cohort cohort : groups) {
                    sizes.add(cohort.size());
                }
                return new Value(MonitoringStore.median(sizes), null, (long) sizes.size());
            }
            case "stories_corrected" -> {
                com.newsrater.dto.ManagementRateDto rate = corrections.storiesCorrected(from, to);
                return new Value(rate.ratio(), (double) rate.numerator(), rate.denominator());
            }
            case "precision", "recall" -> {
                EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(
                        evaluations.representativeAnswers(from, to), evaluationSettings.getMinReviews());
                ManagementEstimateDto estimate =
                        "precision".equals(code) ? estimates.precision() : estimates.recall();
                return new Value(estimate.value(), (double) estimate.numerator(), estimate.denominator());
            }
            default -> {
                return Value.NONE;
            }
        }
    }

    /**
     * A metric with no configured threshold still reports whether it has enough history to read.
     * An incomplete baseline is never "Working normally".
     */
    private String plainStatus(Value current, Value baseline, boolean baselineComplete) {
        if (!baselineComplete || current.value() == null || baseline.value() == null) {
            return "MORE_DATA_NEEDED";
        }
        return "NORMAL";
    }

    private static String direction(Double change) {
        if (change == null) {
            return null;
        }
        if (change > 0) {
            return "UP";
        }
        return change < 0 ? "DOWN" : "FLAT";
    }

    /**
     * The chart line. A bucket with no measurement has no point, so the chart draws a gap instead of a
     * zero, and a cohort bucket younger than 48 hours is still forming.
     */
    private static List<ManagementPointDto> points(
            TreeMap<Instant, MonitoringStore.Stored> series, MetricCatalog.Metric metric) {
        if (series == null || series.isEmpty()) {
            return List.of();
        }
        List<ManagementPointDto> points = new ArrayList<>(series.size());
        for (MonitoringStore.Stored point : series.values()) {
            points.add(new ManagementPointDto(
                    Rates.iso(point.at()),
                    point.value(),
                    point.numerator() == null ? null : Math.round(point.numerator()),
                    point.sample(),
                    point.backfilled()));
        }
        return List.copyOf(points);
    }

    /**
     * The worst status on the page, with an open alert outranking a quiet metric. A current value
     * alone is not "Working normally": the baseline it was compared with has to be complete.
     */
    private static String status(
            List<ManagementMetricDto> metrics, List<ManagementAlertDto> alerts, boolean baselineComplete) {
        for (ManagementAlertDto alert : alerts) {
            if (alert.clearedAt() == null && "NEEDS_ATTENTION".equals(alert.status())) {
                return "NEEDS_ATTENTION";
            }
        }
        for (ManagementAlertDto alert : alerts) {
            if (alert.clearedAt() == null) {
                return "WORTH_CHECKING";
            }
        }
        boolean anyNormal = false;
        String worst = "MORE_DATA_NEEDED";
        for (ManagementMetricDto metric : metrics) {
            if (!metric.available()) {
                continue;
            }
            if ("NEEDS_ATTENTION".equals(metric.status())) {
                worst = "NEEDS_ATTENTION";
            } else if ("WORTH_CHECKING".equals(metric.status()) && !"NEEDS_ATTENTION".equals(worst)) {
                worst = "WORTH_CHECKING";
            } else if ("NORMAL".equals(metric.status())) {
                anyNormal = true;
            }
        }
        if (!"MORE_DATA_NEEDED".equals(worst)) {
            return worst;
        }
        return anyNormal && baselineComplete ? "NORMAL" : "MORE_DATA_NEEDED";
    }

    private static ManagementBaselineDto baselineDto(BaselineCoverage.Result result) {
        return new ManagementBaselineDto(
                result.method(),
                result.methodology(),
                Rates.iso(result.requestedFrom()),
                Rates.iso(result.requestedTo()),
                Rates.iso(result.measuredFrom()),
                Rates.iso(result.measuredTo()),
                result.requestedDays(),
                result.measuredDays(),
                result.observations(),
                result.complete(),
                result.versionScope(),
                result.versionId());
    }

    private ManagementTargetsDto targets() {
        MonitoringSettings.Targets configured = settings.getTargets();
        return new ManagementTargetsDto(
                ratioTarget(configured.getPrecision()),
                ratioTarget(configured.getRecall()),
                ratioTarget(configured.getF1()),
                ratioTarget(configured.getMaxIncorrectGrouping()),
                ratioTarget(configured.getMaxMissedConnection()),
                ratioTarget(configured.getMaxCorrectionRate()));
    }

    /** A configured ratio in [0, 1], or null when it is unset or not a ratio. */
    private static Double ratioTarget(Double value) {
        if (value == null || value.isNaN() || value.isInfinite() || value < 0 || value > 1) {
            return null;
        }
        return value;
    }

    /** One cohort lookup per window, shared by the median and the histogram. */
    private static final class CohortCache {
        private final MonitoringStore store;
        private final Map<String, List<MonitoringStore.Cohort>> values = new HashMap<>();

        private CohortCache(MonitoringStore store) {
            this.store = store;
        }

        private List<MonitoringStore.Cohort> get(Instant from, Instant to) {
            if (from == null || to == null || !from.isBefore(to)) {
                return List.of();
            }
            return values.computeIfAbsent(from.toEpochMilli() + ":" + to.toEpochMilli(),
                    ignored -> store.cohorts(from, to));
        }
    }

    private List<ManagementAlertDto> alerts(DriftDetector.Windows windows) {
        List<ManagementAlertDto> dtos = new ArrayList<>();
        for (AlertStore.Alert alert : alerts.alertsIn(windows.from(), windows.to())) {
            dtos.add(new ManagementAlertDto(
                    alert.id(),
                    alert.metricCode(),
                    alert.category(),
                    alert.status(),
                    Rates.iso(alert.startedAt()),
                    Rates.iso(alert.lastSeenAt()),
                    Rates.iso(alert.clearedAt()),
                    alert.previousValue(),
                    alert.currentValue(),
                    alert.previousSample(),
                    alert.currentSample(),
                    alert.affectedArticles(),
                    AlertStore.decodeFactors(alert.factors()),
                    AlertStore.decodeRefs(alert.exampleRefs()),
                    alert.versionBefore(),
                    alert.versionAfter()));
        }
        return List.copyOf(dtos);
    }

    /** The stories behind one chart point. */
    public ManagementPointDetailDto pointDetail(String metricCode, String at, String bucket, int page) {
        MetricCatalog.Metric metric = MetricCatalog.metric(metricCode);
        if (metric == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown measurement.");
        }
        String bucketSize = MonitoringStore.HOUR.equals(bucket) ? MonitoringStore.HOUR : MonitoringStore.DAY;
        Instant start;
        try {
            start = MonitoringStore.floor(Instant.parse(at), bucketSize);
        } catch (DateTimeParseException | NullPointerException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A date could not be read.");
        }
        Instant end = start.plus(Duration.ofSeconds(MonitoringStore.seconds(bucketSize)));
        MonitoringStore.Stored point = store.points(bucketSize, start, end)
                .getOrDefault(metricCode, new TreeMap<>()).get(start);
        int pageNumber = Math.max(0, page);
        List<Long> eventKeys = alerts.events(metricCode, start, end, (pageNumber + 1) * POINT_PAGE);
        List<Long> visible = eventKeys.subList(Math.min(eventKeys.size(), pageNumber * POINT_PAGE), eventKeys.size());
        ManagementIndex.Snapshot snapshot = index.snapshot();
        List<ManagementStoryRowDto> rows = new ArrayList<>(visible.size());
        for (Long eventKey : visible) {
            ManagementIndex.Entry entry = snapshot.byEvent(eventKey);
            if (entry != null) {
                rows.add(ManagementStoryService.row(entry));
            }
        }
        return new ManagementPointDetailDto(
                metricCode,
                Rates.iso(start),
                bucketSize,
                point == null ? null : point.value(),
                point == null || point.numerator() == null ? null : Math.round(point.numerator()),
                point == null ? null : point.sample(),
                List.copyOf(rows),
                alerts.eventCount(metricCode, start, end));
    }

    /** Recorded algorithm versions, newest first. History starts when the registry first ran. */
    public List<ManagementVersionDto> versions() {
        List<AlgorithmVersionRegistry.Row> history = versions.history();
        Map<String, AlgorithmVersionRegistry.Activity> activity = versions.activity();
        Map<Long, Boolean> truth = evaluationStore.benchmarkTruth();
        List<ManagementVersionDto> dtos = new ArrayList<>(history.size());
        for (int i = 0; i < history.size(); i++) {
            AlgorithmVersionRegistry.Row row = history.get(i);
            Map<String, String> older = i + 1 < history.size() ? history.get(i + 1).thresholds() : null;
            dtos.add(version(row, activity.get(row.versionId()), truth,
                    AlgorithmVersionRegistry.changedThresholds(row.thresholds(), older)));
        }
        return List.copyOf(dtos);
    }

    private ManagementVersionDto version(
            AlgorithmVersionRegistry.Row row,
            AlgorithmVersionRegistry.Activity activity,
            Map<Long, Boolean> truth,
            List<String> changed) {
        Benchmark benchmark = benchmark(row.versionId(), truth);
        List<ManagementThresholdDto> thresholds = new ArrayList<>();
        row.thresholds().forEach((name, value) -> thresholds.add(new ManagementThresholdDto(name, value)));
        return new ManagementVersionDto(
                row.versionId(),
                row.engineVersion(),
                row.embedderVersion(),
                row.configHash(),
                List.copyOf(thresholds),
                Rates.iso(row.firstSeenAt()),
                Rates.iso(row.lastSeenAt()),
                row.versionId().equals(versions.currentId()),
                row.backfilled(),
                activity == null ? null : activity.decisions(),
                activity == null ? null : activity.averageDecisionMs(),
                activity == null ? null : activity.averagePassMs(),
                benchmark.precision(),
                benchmark.recall(),
                changed);
    }

    /** One version's score on the frozen benchmark, against the human answers for the same pairs. */
    private record Benchmark(ManagementEstimateDto precision, ManagementEstimateDto recall, long shared) {
    }

    private Benchmark benchmark(String versionId, Map<Long, Boolean> truth) {
        Map<Long, Boolean> predictions = evaluationStore.benchmarkResults(versionId);
        long predictedSame = 0;
        long predictedSameCorrect = 0;
        long actualSame = 0;
        long actualSameFound = 0;
        long shared = 0;
        for (Map.Entry<Long, Boolean> prediction : predictions.entrySet()) {
            Boolean answer = truth.get(prediction.getKey());
            if (answer == null) {
                continue;
            }
            shared++;
            if (Boolean.TRUE.equals(prediction.getValue())) {
                predictedSame++;
                if (answer) {
                    predictedSameCorrect++;
                }
            }
            if (answer) {
                actualSame++;
                if (Boolean.TRUE.equals(prediction.getValue())) {
                    actualSameFound++;
                }
            }
        }
        int minimum = evaluationSettings.getMinReviews();
        return new Benchmark(
                EvaluationEstimator.plain(predictedSameCorrect, predictedSame, minimum),
                EvaluationEstimator.plain(actualSameFound, actualSame, minimum),
                shared);
    }

    /** Two versions on the same reviewed benchmark pairs. */
    public ManagementVersionComparisonDto compare(String first, String second) {
        AlgorithmVersionRegistry.Row left = versions.find(first);
        AlgorithmVersionRegistry.Row right = versions.find(second);
        if (left == null || right == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Version not found");
        }
        Map<Long, Boolean> truth = evaluationStore.benchmarkTruth();
        Map<Long, Boolean> leftResults = evaluationStore.benchmarkResults(first);
        Map<Long, Boolean> rightResults = evaluationStore.benchmarkResults(second);
        long shared = 0;
        long agreements = 0;
        List<Long> disagreeing = new ArrayList<>();
        for (Map.Entry<Long, Boolean> entry : leftResults.entrySet()) {
            Boolean other = rightResults.get(entry.getKey());
            if (other == null || !truth.containsKey(entry.getKey())) {
                continue;
            }
            shared++;
            if (entry.getValue().equals(other)) {
                agreements++;
            } else {
                disagreeing.add(entry.getKey());
            }
        }
        Benchmark leftScore = benchmark(first, truth);
        Benchmark rightScore = benchmark(second, truth);
        Map<String, AlgorithmVersionRegistry.Activity> activity = versions.activity();
        return new ManagementVersionComparisonDto(
                version(left, activity.get(first), truth,
                        AlgorithmVersionRegistry.changedThresholds(left.thresholds(), right.thresholds())),
                version(right, activity.get(second), truth, List.of()),
                shared,
                agreements,
                disagreeing.size(),
                leftScore.precision(),
                rightScore.precision(),
                leftScore.recall(),
                rightScore.recall(),
                examples(disagreeing));
    }

    /** Up to five pairs the two versions decided differently. */
    private List<ManagementEvaluationPairDto> examples(List<Long> pairKeys) {
        if (pairKeys.isEmpty()) {
            return List.of();
        }
        return evaluations.pairs(pairKeys.subList(0, Math.min(5, pairKeys.size())));
    }

    /**
     * Overview section D: verified accuracy when enough reviews exist, plus the grouping measurements
     * the administrator reads first, each against the period before it.
     */
    public ManagementGroupingSummaryDto groupingSummary() {
        Instant now = Instant.now();
        DriftDetector.Windows windows = windows("7d", null, null, now);
        Map<String, DriftDetector.Reading> readings = drift.readings(windows);
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> points =
                store.points(windows.bucket(), MonitoringStore.floor(windows.from(), windows.bucket()), windows.to());
        Map<String, TreeMap<Instant, MonitoringStore.Stored>> baseline =
                store.points(MonitoringStore.DAY,
                        MonitoringStore.floor(windows.baselineFrom(), MonitoringStore.DAY), windows.baselineTo());
        List<ManagementMetricDto> metrics = new ArrayList<>();
        CohortCache cohorts = new CohortCache(store);
        boolean baselineComplete = drift.coverage(windows).complete();
        for (String code : List.of("single_article_share", "average_story_size", "stories_corrected")) {
            MetricCatalog.Metric metric = MetricCatalog.metric(code);
            metrics.add(metric(metric, windows, readings.get(code), points.get(code), baseline.get(code), baselineComplete, cohorts));
        }
        ManagementAccuracyDto accuracy = evaluations.accuracy(
                EvaluationService.ROLLING, windows.from(), windows.to(), windows.bucket());
        return new ManagementGroupingSummaryDto(
                status(metrics, alerts(windows), baselineComplete),
                accuracy.completedReviews(),
                accuracy.precision(),
                accuracy.recall(),
                accuracy.f1(),
                List.copyOf(metrics),
                Rates.iso(windows.from()),
                Rates.iso(windows.to()),
                Rates.iso(windows.baselineFrom()),
                Rates.iso(windows.baselineTo()));
    }
}
