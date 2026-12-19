package com.newsrater.management;

import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementFactorDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes the stored measurements and opens, updates, and clears changes in performance.
 *
 * <p>It runs on its own schedule, in its own transaction, and catches every failure, which it records
 * as a failed task. It is never called from the collecting or grouping threads, so a monitoring
 * problem cannot interrupt collecting, grouping, or publishing. It writes nothing a reader sees and
 * nothing the grouping step reads.
 *
 * <p>The first run backfills history from rows that already carry their own timestamps, and every
 * point whose bucket closed before monitoring began is marked backfilled. Measurements that depend on
 * state nobody recorded start at the first run instead of being invented.
 */
@Component
public class MonitoringJob {

    private static final Logger log = LoggerFactory.getLogger(MonitoringJob.class);

    /** Hourly points are kept for the Last 24 hours range and a little history around it. */
    private static final int BACKFILL_HOUR_DAYS = 7;

    /** The daily backfill reaches this far back at most, so a first run on an old corpus still finishes. */
    private static final int BACKFILL_DAY_LIMIT = 180;

    /** A group's size is only final 48 hours after its bucket ends, so recent daily points are redone. */
    private static final int MATURING_DAYS = 3;

    private final MonitoringStore store;
    private final DriftDetector drift;
    private final MonitoringSettings settings;
    private final AlgorithmVersionRegistry versions;
    private final AlertStore alerts;
    private final GroupingSignals signals;
    private final FeatureFlags flags;
    private final JobRecorder jobs;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final ManagementHealthService health;
    private final HealthIncidentService ops;

    public MonitoringJob(
            MonitoringStore store,
            DriftDetector drift,
            MonitoringSettings settings,
            AlgorithmVersionRegistry versions,
            AlertStore alerts,
            GroupingSignals signals,
            FeatureFlags flags,
            JobRecorder jobs,
            JdbcTemplate jdbc,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager,
            ManagementHealthService health,
            HealthIncidentService ops) {
        this.store = store;
        this.drift = drift;
        this.settings = settings;
        this.versions = versions;
        this.alerts = alerts;
        this.signals = signals;
        this.flags = flags;
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.events = events;
        this.health = health;
        this.ops = ops;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "${news-rater.monitoring.snapshot-delay:PT5M}",
            initialDelayString = "${news-rater.monitoring.initial-delay:PT1M}")
    public void snapshot() {
        if (!flags.isMonitoring()) {
            return;
        }
        Instant started = Instant.now();
        try {
            Integer written = transactions.execute(tx -> run(Instant.now()));
            jobs.succeeded(JobRecorder.MONITORING, started, written == null ? 0 : written);
            try {
                ops.sync(health.health().processes(), Instant.now());
            } catch (RuntimeException ex) {
                log.warn("monitor.ops.fail code={}", JobRecorder.code(ex));
            }
        } catch (RuntimeException ex) {
            log.warn("monitor.job.fail job=MONITORING code={}", JobRecorder.code(ex));
            jobs.failed(JobRecorder.MONITORING, started, ex);
        }
    }

    /** One pass: backfill when there is no history yet, refresh recent buckets, then check for drift. */
    int run(Instant now) {
        int written = 0;
        boolean first = !store.hasPoints();
        Instant began = first ? began(now) : firstStoredBucket(now);
        if (first) {
            written += backfill(now, began);
            baselineDistributions(now);
        }
        written += write(MonitoringStore.HOUR, now.minus(Duration.ofHours(2)), now, began);
        written += write(MonitoringStore.DAY, now.minus(Duration.ofDays(MATURING_DAYS)), now, began);
        written += currentState(now, began);
        check(now);
        return written;
    }

    /**
     * When monitoring began measuring. Everything whose bucket closed earlier is backfilled, because it
     * was worked out later from stored rows rather than measured as it happened.
     */
    private Instant began(Instant now) {
        return MonitoringStore.floor(now, MonitoringStore.HOUR);
    }

    private Instant firstStoredBucket(Instant now) {
        Instant stored = store.historyStart();
        return stored == null ? began(now) : stored;
    }

    /**
     * Rebuilds history from rows that carry their own time: collected articles, recorded decisions,
     * traces, collection runs, and corrections. A chart can then show which part of the line was
     * measured as it happened and which part was worked out later.
     */
    int backfill(Instant now, Instant began) {
        Instant earliest = store.earliestActivity();
        if (earliest == null) {
            return 0;
        }
        Instant dayFrom = latest(earliest, now.minus(Duration.ofDays(BACKFILL_DAY_LIMIT)));
        int written = write(MonitoringStore.DAY, dayFrom, now, began);
        written += write(MonitoringStore.HOUR, latest(earliest, now.minus(Duration.ofDays(BACKFILL_HOUR_DAYS))),
                now, began);
        log.info("monitor.backfill from={} points={}", dayFrom, written);
        return written;
    }

    private static Instant latest(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    private int write(String bucket, Instant from, Instant to, Instant began) {
        Instant start = MonitoringStore.floor(from, bucket);
        Map<String, Map<Instant, MonitoringStore.Agg>> points = store.compute(start, to, bucket);
        store.upsert(bucket, points, versions.currentId(), Instant.now(), began);
        int written = 0;
        for (Map<Instant, MonitoringStore.Agg> byBucket : points.values()) {
            written += byBucket.size();
        }
        return written;
    }

    /**
     * The two measurements that describe the corpus as it stands rather than a period: how many
     * automatic groupings are still close calls nobody has confirmed, and how many stories still look
     * like they cover the same event. Each pass records today's observation.
     */
    private int currentState(Instant now, Instant began) {
        Instant day = MonitoringStore.floor(now, MonitoringStore.DAY);
        Map<String, Map<Instant, MonitoringStore.Agg>> points = new HashMap<>();
        points.put("possible_incorrect_merges",
                Map.of(day, MonitoringStore.Agg.count(signals.possibleMistakes().size())));
        points.put("possible_missed_matches",
                Map.of(day, MonitoringStore.Agg.count(signals.possibleDuplicates(now).size())));
        store.upsert(MonitoringStore.DAY, points, versions.currentId(), now, began);
        return points.size();
    }

    /**
     * One {@code BASELINE} row of political coverage for every published grouped story that has none,
     * computed now and labelled as computed now. Stories published before the history table existed have
     * no earlier row, and none is invented for them.
     */
    private void baselineDistributions(Instant now) {
        List<long[]> missing = jdbc.query("""
                SELECT e.event_key, e.story_key, e.member_version
                FROM cluster.dim_event e
                WHERE e.story_key IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM cluster.fact_distribution d WHERE d.event_key = e.event_key)
                """, (rs, row) -> new long[] {rs.getLong("event_key"), rs.getLong("story_key"),
                rs.getLong("member_version")});
        for (long[] story : missing) {
            jdbc.update("""
                    INSERT INTO cluster.fact_distribution (
                        event_key, story_key, member_version, left_count, lean_left_count, center_count,
                        lean_right_count, right_count, untracked_count, tracked_total, left_pct, center_pct,
                        right_pct, reason_code, article_key, outlet_bias, occurred_at)
                    SELECT ?, ?, ?,
                        SUM(CASE WHEN o.bias = 'LEFT' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias = 'LEAN_LEFT' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias = 'CENTER' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias = 'LEAN_RIGHT' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias = 'RIGHT' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias IS NULL OR o.bias = 'UNTRACKED' THEN 1 ELSE 0 END),
                        SUM(CASE WHEN o.bias IS NULL OR o.bias = 'UNTRACKED' THEN 0 ELSE 1 END),
                        0, 0, 0, 'BASELINE', NULL, NULL, ?
                    FROM PUBLIC.fact_article a
                    LEFT JOIN PUBLIC.dim_outlet o ON o.outlet_key = a.outlet_key
                    WHERE a.story_key = ?
                    """, story[0], story[1], story[2], Rates.ts(now), story[1]);
        }
        if (!missing.isEmpty()) {
            log.info("monitor.baseline stories={}", missing.size());
        }
    }

    /**
     * Compares the current window with the rolling baseline for each watched metric and opens, keeps, or
     * clears one alert per metric. An alert only explains: it never retrains anything, changes a
     * threshold, or changes how articles are grouped. A grouping metric opens a grouping alert and an
     * accuracy metric opens an accuracy alert, so the two can never be read as each other.
     */
    void check(Instant now) {
        DriftDetector.Windows windows = windows(now);
        Map<String, DriftDetector.Reading> readings = drift.readings(windows);
        boolean baselineComplete = drift.coverage(windows).complete();
        for (String code : DriftDetector.WATCHED) {
            DriftDetector.Reading reading = readings.get(code);
            if (reading == null) {
                continue;
            }
            String status = DriftDetector.status(reading, settings, baselineComplete);
            AlertStore.Alert open = alerts.open(code);
            boolean alerting = "WORTH_CHECKING".equals(status) || "NEEDS_ATTENTION".equals(status);
            if (!alerting) {
                if (open != null) {
                    alerts.clear(open.id(), now);
                    log.info("monitor.alert.cleared metric={}", code);
                    events.publishEvent(new ManagementChanged(
                            "PERFORMANCE_ALERT_CLEARED", "ALGORITHM", null, null, null));
                }
                continue;
            }
            List<ManagementFactorDto> factors = new ArrayList<>(drift.factors(windows, code));
            MetricCatalog.Metric metric = MetricCatalog.metric(code);
            AlertStore.Alert alert = new AlertStore.Alert(
                    open == null ? 0L : open.id(),
                    code,
                    metric == null ? "GROUPING" : metric.category(),
                    status,
                    open == null ? windows.from() : open.startedAt(),
                    now,
                    null,
                    reading.baseline(),
                    reading.current(),
                    reading.baselineSample(),
                    reading.currentSample(),
                    affected(reading),
                    AlertStore.encodeFactors(factors),
                    String.join(",", alerts.exampleRefs(code, windows.from(), windows.to())),
                    before(windows),
                    after(windows));
            if (open == null) {
                alerts.openAlert(alert);
                log.info("monitor.alert metric={} status={} previous={} current={}",
                        code, status, reading.baseline(), reading.current());
                events.publishEvent(new ManagementChanged("PERFORMANCE_ALERT", "ALGORITHM", null, null, null));
            } else {
                alerts.update(open.id(), alert);
            }
        }
    }

    /** The current window, the baseline before it, and the bucket the comparison reads. */
    DriftDetector.Windows windows(Instant now) {
        Instant to = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
        Instant from = to.minus(Duration.ofDays(settings.getCurrentDays()));
        Instant baselineFrom = from.minus(Duration.ofDays(settings.getBaselineDays()));
        return new DriftDetector.Windows(from, to, baselineFrom, from, MonitoringStore.DAY);
    }

    /** How many items the change covers: the numerator of the current window, when there is one. */
    private static Long affected(DriftDetector.Reading reading) {
        return reading.currentNumerator() == null ? null : Math.round(reading.currentNumerator());
    }

    private String before(DriftDetector.Windows windows) {
        DriftDetector.VersionChange change = drift.versionChange(windows.from(), windows.to());
        return change == null ? null : change.before();
    }

    private String after(DriftDetector.Windows windows) {
        DriftDetector.VersionChange change = drift.versionChange(windows.from(), windows.to());
        return change == null ? null : change.after();
    }
}
