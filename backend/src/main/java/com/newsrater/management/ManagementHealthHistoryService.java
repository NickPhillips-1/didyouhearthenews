package com.newsrater.management;

import com.newsrater.cluster.Embedder;
import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementAvailabilityDto;
import com.newsrater.dto.ManagementAvailabilityIntervalDto;
import com.newsrater.dto.ManagementAvailabilityReportDto;
import com.newsrater.dto.ManagementHealthMarkerDto;
import com.newsrater.dto.ManagementHealthSeriesDto;
import com.newsrater.dto.ManagementJobDto;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementServiceDetailDto;
import com.newsrater.ingest.IngestSettings;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Charts and job history for System health. Read on demand, not on every live refresh.
 * Buckets with no stored runs are null. Unmonitored time is not counted as uptime.
 */
@Service
public class ManagementHealthHistoryService {

    private static final int SAMPLE_CAP = 20_000;

    private static final long DAY = 86_400L;

    private static final long HOUR = 3_600L;

    private static final long FIVE_MINUTES = 300L;

    private final JdbcTemplate jdbc;

    private final FeatureFlags flags;

    private final Duration poll;

    private final Duration lease;

    public ManagementHealthHistoryService(
            JdbcTemplate jdbc,
            FeatureFlags flags,
            IngestSettings ingest,
            @Value("${news-rater.ingest.poll-delay:60000}") long pollDelayMs) {
        this.jdbc = jdbc;
        this.flags = flags;
        this.poll = Duration.ofMillis(pollDelayMs <= 0 ? 60000 : pollDelayMs);
        this.lease = ingest.getLeaseFor() == null ? Duration.ofMinutes(5) : ingest.getLeaseFor();
    }

    public ManagementHealthSeriesDto series(String service, String metric, String range) {
        String code = normalize(service);
        String selected = metric == null || metric.isBlank() ? "succeeded" : metric.trim().toLowerCase(Locale.ROOT);
        Window window = window(range, Instant.now());
        if ("pending".equals(selected)) {
            return blank(code, selected, window, "COUNT", "Queue depth is not stored over time.");
        }
        if ("e2e".equals(selected)) {
            return blank(code, selected, window, "MILLISECONDS",
                    "End-to-end article time is not recorded as one measurement.");
        }
        if (!known(selected)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        }
        return switch (code) {
            case "COLLECTION" -> render(code, selected, window, loadCollection(window), loadCollection(previous(window)));
            case "GROUPING" -> render(code, selected, window, loadGrouping(window), loadGrouping(previous(window)));
            case "PROCESSING" -> render(code, selected, window, loadProcessing(window), loadProcessing(previous(window)));
            case "EMBEDDING" -> render(code, selected, window, loadEmbedding(window), loadEmbedding(previous(window)));
            case "COVERAGE" -> render(code, selected, window, loadSimple("cluster.fact_distribution", "occurred_at", window),
                    loadSimple("cluster.fact_distribution", "occurred_at", previous(window)));
            case "PUBLISHING" -> render(code, selected, window, loadPublishing(window), loadPublishing(previous(window)));
            case "LIVE_UPDATES", "DATABASE" -> blank(code, selected, window, unit(selected),
                    "This check is not stored over time.");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown service.");
        };
    }

    public ManagementAvailabilityReportDto availability() {
        Instant now = Instant.now();
        Window window = new Window("14d", floor(now, DAY).plusSeconds(DAY).minus(Duration.ofDays(14)),
                floor(now, DAY).plusSeconds(DAY), DAY, false);
        List<ManagementAvailabilityDto> services = new ArrayList<>();
        services.add(availability("COLLECTION", loadCollection(window), window,
                "Availability uses completed collection time. Days with no runs are left out."));
        services.add(availability("GROUPING", loadGrouping(window), window,
                "Availability uses completed grouping passes. Processing and embedding run in this pass."));
        for (String code : List.of("PROCESSING", "EMBEDDING", "COVERAGE", "PUBLISHING", "LIVE_UPDATES", "DATABASE")) {
            services.add(unknown(code, window, unknownNote(code)));
        }
        return new ManagementAvailabilityReportDto(Rates.iso(now), "Last 14 days", services);
    }

    public ManagementServiceDetailDto detail(String service) {
        String code = normalize(service);
        return switch (code) {
            case "COLLECTION" -> new ManagementServiceDetailDto(code, null, collectionConfig(),
                    List.of(), List.of("PROCESSING", "EMBEDDING", "GROUPING"), collectionJobs(), null);
            case "PROCESSING" -> new ManagementServiceDetailDto(code, null,
                    "Reads each headline inside the grouping pass.",
                    List.of("COLLECTION"), List.of("GROUPING"), List.of(),
                    "Decisions are recorded on the grouping pass, not as separate jobs.");
            case "EMBEDDING" -> new ManagementServiceDetailDto(code, Embedder.VERSION,
                    "Local fingerprint " + Embedder.VERSION + ". There is no separate embedding service.",
                    List.of("COLLECTION"), List.of("GROUPING"), List.of(),
                    "Fingerprints are written during the grouping pass.");
            case "GROUPING" -> new ManagementServiceDetailDto(code, null,
                    "Clustering " + (flags.isCluster() ? "on" : "off") + ". Poll " + poll + ".",
                    List.of("COLLECTION", "EMBEDDING"), List.of("PUBLISHING"), groupingJobs(), null);
            case "COVERAGE" -> new ManagementServiceDetailDto(code, null,
                    "Calculated when a story is published.",
                    List.of("PUBLISHING"), List.of(), List.of(),
                    "Coverage is a calculation, not a job queue.");
            case "PUBLISHING" -> new ManagementServiceDetailDto(code, null,
                    "Publishing follows a completed grouping pass.",
                    List.of("GROUPING"), List.of("COVERAGE"), List.of(),
                    "A published story is recorded as an update, not as a separate job.");
            case "LIVE_UPDATES" -> new ManagementServiceDetailDto(code, null,
                    "Sends management changes to this browser.",
                    List.of(), List.of(), List.of(),
                    "Live updates are not stored as jobs.");
            case "DATABASE" -> new ManagementServiceDetailDto(code, null,
                    "Checked with one SELECT 1 when this page loads.",
                    List.of(), List.of(), List.of(),
                    "The connectivity check is not a job.");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown service.");
        };
    }

    private ManagementHealthSeriesDto render(String code, String metric, Window window, Loaded current, Loaded previous) {
        if (unsupported(code, metric)) {
            return blank(code, metric, window, unit(metric), unsupportedNote(code, metric));
        }
        List<Instant> buckets = buckets(window);
        List<Long> samples = current.capped ? List.of() : current.samples;
        HealthRules.Percentiles percentiles = "latency".equals(metric)
                ? HealthRules.percentiles(samples) : HealthRules.Percentiles.none(samples.size());
        List<ManagementPointDto> points = new ArrayList<>();
        List<ManagementPointDto> earlier = new ArrayList<>();
        long ok = 0;
        long bad = 0;
        long items = 0;
        double okSeconds = 0;
        double badSeconds = 0;
        long previousOk = 0;
        long previousBad = 0;
        long previousItems = 0;
        double previousOkSeconds = 0;
        double previousBadSeconds = 0;
        for (int index = 0; index < buckets.size(); index++) {
            Instant at = buckets.get(index);
            long key = at.getEpochSecond() / window.size();
            Tally tally = current.buckets.get(key);
            Tally before = previous.buckets.get(previousKey(window, index));
            if (tally != null) {
                ok += tally.ok;
                bad += tally.bad;
                items += tally.items;
                okSeconds += tally.okSeconds;
                badSeconds += tally.badSeconds;
            }
            if (before != null) {
                previousOk += before.ok;
                previousBad += before.bad;
                previousItems += before.items;
                previousOkSeconds += before.okSeconds;
                previousBadSeconds += before.badSeconds;
            }
            points.add(point(at, value(metric, tally, current.bucketSamples.get(key), current.capped)));
            earlier.add(point(at, value(metric, before, previous.bucketSamples.get(previousKey(window, index)), previous.capped)));
        }
        Double now = headline(metric, ok, bad, items, okSeconds, badSeconds, percentiles);
        Double then = headline(metric, previousOk, previousBad, previousItems, previousOkSeconds, previousBadSeconds,
                "latency".equals(metric) ? HealthRules.percentiles(previous.capped ? List.of() : previous.samples)
                        : HealthRules.Percentiles.none(0));
        String note = note(window, current.capped, metric, percentiles);
        return new ManagementHealthSeriesDto(code, metric, window.key(), unit(metric),
                window.size() >= DAY ? "DAY" : "HOUR", points, earlier, now, then,
                now == null || then == null ? null : now - then,
                "latency".equals(metric) ? percentiles.p50() : null,
                "latency".equals(metric) ? percentiles.p95() : null,
                "latency".equals(metric) ? percentiles.p99() : null,
                "latency".equals(metric) ? percentiles.sample() : null,
                note, current.markers);
    }

    private ManagementAvailabilityDto availability(String code, Loaded loaded, Window window, String note) {
        List<ManagementAvailabilityIntervalDto> intervals = new ArrayList<>();
        long monitored = 0;
        long success = 0;
        long gaps = 0;
        for (Instant start : buckets(window)) {
            long key = start.getEpochSecond() / window.size();
            Instant end = start.plusSeconds(window.size());
            Tally tally = loaded.buckets.get(key);
            if (tally == null || tally.ok + tally.bad == 0) {
                gaps += window.size();
                intervals.add(new ManagementAvailabilityIntervalDto(Rates.iso(start), Rates.iso(end), "UNKNOWN",
                        "Not monitored", null));
                continue;
            }
            long seconds = Math.round(tally.okSeconds + tally.badSeconds);
            monitored += seconds;
            success += Math.round(tally.okSeconds);
            String status;
            String reason;
            if (tally.bad == 0) {
                status = "HEALTHY";
                reason = "Completed";
            } else if (tally.ok == 0) {
                status = "FAILED";
                reason = "Failed";
            } else {
                status = "DEGRADED";
                reason = "Some runs failed";
            }
            intervals.add(new ManagementAvailabilityIntervalDto(Rates.iso(start), Rates.iso(end), status, reason,
                    seconds == 0 ? null : seconds));
        }
        Double ratio = monitored <= 0 ? null : Rates.ratio(success, monitored);
        return new ManagementAvailabilityDto(code, ratio, monitored, gaps, note, intervals);
    }

    private ManagementAvailabilityDto unknown(String code, Window window, String note) {
        List<ManagementAvailabilityIntervalDto> intervals = new ArrayList<>();
        for (Instant start : buckets(window)) {
            Instant end = start.plusSeconds(window.size());
            intervals.add(new ManagementAvailabilityIntervalDto(Rates.iso(start), Rates.iso(end), "UNKNOWN",
                    "Not monitored", null));
        }
        return new ManagementAvailabilityDto(code, null, 0L, window.size() * buckets(window).size(), note, intervals);
    }

    private Loaded loadCollection(Window window) {
        Map<Long, Tally> buckets = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM finished_at) / %d) AS BIGINT) AS bucket,
                       SUM(CASE WHEN status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS ok,
                       SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END) AS bad,
                       SUM(CASE WHEN status = 'SUCCEEDED' THEN COALESCE(updated_count, 0) ELSE 0 END) AS items,
                       SUM(CASE WHEN status = 'SUCCEEDED' AND started_at IS NOT NULL THEN
                           GREATEST(EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at), 0) ELSE 0 END) AS ok_s,
                       SUM(CASE WHEN status = 'FAILED' AND started_at IS NOT NULL THEN
                           GREATEST(EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at), 0) ELSE 0 END) AS bad_s
                FROM ingest.fact_ingestion_run
                WHERE finished_at >= ? AND finished_at < ? AND status IN ('SUCCEEDED', 'FAILED')
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM finished_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        boolean capped = count("""
                SELECT COUNT(*) FROM ingest.fact_ingestion_run
                WHERE finished_at >= ? AND finished_at < ? AND started_at IS NOT NULL
                """, window) > SAMPLE_CAP;
        Map<Long, List<Long>> samples = new HashMap<>();
        List<Long> all = new ArrayList<>();
        if (!capped) {
            jdbc.query("""
                    SELECT finished_at,
                           (EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at)) * 1000 AS ms
                    FROM ingest.fact_ingestion_run
                    WHERE finished_at >= ? AND finished_at < ? AND started_at IS NOT NULL
                      AND status IN ('SUCCEEDED', 'FAILED')
                    ORDER BY finished_at
                    """, rs -> {
                Instant at = Rates.instant(rs, "finished_at");
                Double ms = Rates.nullableDouble(rs, "ms");
                if (at == null || ms == null || ms < 0) {
                    return;
                }
                long value = Math.round(ms);
                long key = at.getEpochSecond() / window.size();
                samples.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
                all.add(value);
            }, Rates.ts(window.start()), Rates.ts(window.end()));
        }
        List<ManagementHealthMarkerDto> markers = jdbc.query("""
                SELECT finished_at FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED' AND finished_at >= ? AND finished_at < ?
                ORDER BY finished_at DESC
                FETCH FIRST 30 ROWS ONLY
                """, (rs, row) -> new ManagementHealthMarkerDto(Rates.iso(Rates.instant(rs, "finished_at")),
                "Collection failed"), Rates.ts(window.start()), Rates.ts(window.end()));
        return new Loaded(buckets, all, capped, samples, markers);
    }

    private Loaded loadGrouping(Window window) {
        Map<Long, Tally> buckets = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT) AS bucket,
                       COUNT(*) AS ok,
                       0 AS bad,
                       COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0) AS items,
                       COALESCE(SUM(elapsed_ms), 0) / 1000.0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_run
                WHERE started_at >= ? AND started_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        mergeFailures(buckets, window, JobRecorder.GROUPING);
        boolean capped = count("SELECT COUNT(*) FROM cluster.fact_run WHERE started_at >= ? AND started_at < ?", window) > SAMPLE_CAP;
        Map<Long, List<Long>> samples = new HashMap<>();
        List<Long> all = new ArrayList<>();
        if (!capped) {
            jdbc.query("""
                    SELECT started_at, elapsed_ms FROM cluster.fact_run
                    WHERE started_at >= ? AND started_at < ?
                    ORDER BY started_at
                    """, rs -> {
                Instant at = Rates.instant(rs, "started_at");
                Long ms = Rates.nullableLong(rs, "elapsed_ms");
                if (at == null || ms == null || ms < 0) {
                    return;
                }
                long key = at.getEpochSecond() / window.size();
                samples.computeIfAbsent(key, ignored -> new ArrayList<>()).add(ms);
                all.add(ms);
            }, Rates.ts(window.start()), Rates.ts(window.end()));
        }
        List<ManagementHealthMarkerDto> markers = jdbc.query("""
                SELECT started_at FROM cluster.fact_job_run
                WHERE job = ? AND status = 'FAILED' AND started_at >= ? AND started_at < ?
                ORDER BY started_at DESC
                FETCH FIRST 30 ROWS ONLY
                """, (rs, row) -> new ManagementHealthMarkerDto(Rates.iso(Rates.instant(rs, "started_at")),
                "Grouping failed"), JobRecorder.GROUPING, Rates.ts(window.start()), Rates.ts(window.end()));
        return new Loaded(buckets, all, capped, samples, markers);
    }

    private Loaded loadProcessing(Window window) {
        Map<Long, Tally> buckets = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM occurred_at) / %d) AS BIGINT) AS bucket,
                       COUNT(*) AS ok,
                       0 AS bad,
                       COUNT(*) AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_audit
                WHERE actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE')
                  AND occurred_at >= ? AND occurred_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM occurred_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        Map<Long, Tally> failures = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM a.inserted_at) / %d) AS BIGINT) AS bucket,
                       0 AS ok,
                       COUNT(*) AS bad,
                       0 AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.state = 'UNPUBLISHABLE' AND a.inserted_at >= ? AND a.inserted_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM a.inserted_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        failures.forEach((key, tally) -> buckets.computeIfAbsent(key, ignored -> new Tally()).bad += tally.bad);
        boolean capped = count("""
                SELECT COUNT(*) FROM cluster.fact_trace
                WHERE rank_no = 0 AND occurred_at >= ? AND occurred_at < ?
                """, window) > SAMPLE_CAP;
        Map<Long, List<Long>> samples = new HashMap<>();
        List<Long> all = new ArrayList<>();
        if (!capped) {
            jdbc.query("""
                    SELECT occurred_at, elapsed_ms FROM cluster.fact_trace
                    WHERE rank_no = 0 AND occurred_at >= ? AND occurred_at < ?
                    ORDER BY occurred_at
                    """, rs -> {
                Instant at = Rates.instant(rs, "occurred_at");
                Long ms = Rates.nullableLong(rs, "elapsed_ms");
                if (at == null || ms == null || ms < 0) {
                    return;
                }
                long key = at.getEpochSecond() / window.size();
                samples.computeIfAbsent(key, ignored -> new ArrayList<>()).add(ms);
                all.add(ms);
            }, Rates.ts(window.start()), Rates.ts(window.end()));
        }
        return new Loaded(buckets, all, capped, samples, List.of());
    }

    private Loaded loadEmbedding(Window window) {
        Map<Long, Tally> buckets = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT) AS bucket,
                       COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0) AS ok,
                       0 AS bad,
                       COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0) AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_run
                WHERE started_at >= ? AND started_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        Map<Long, Tally> blanks = aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM a.inserted_at) / %d) AS BIGINT) AS bucket,
                       0 AS ok,
                       COUNT(*) AS bad,
                       0 AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_feature f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                WHERE TRIM(f.normalized_headline) = '' AND a.inserted_at >= ? AND a.inserted_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM a.inserted_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window);
        blanks.forEach((key, tally) -> buckets.computeIfAbsent(key, ignored -> new Tally()).bad += tally.bad);
        return new Loaded(buckets, List.of(), false, Map.of(), List.of());
    }

    private Loaded loadPublishing(Window window) {
        return new Loaded(aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM occurred_at) / %d) AS BIGINT) AS bucket,
                       COUNT(*) AS ok,
                       0 AS bad,
                       COUNT(*) AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM cluster.fact_audit
                WHERE action = 'BRIEFING' AND occurred_at >= ? AND occurred_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM occurred_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), window), List.of(), false, Map.of(), List.of());
    }

    private Loaded loadSimple(String table, String column, Window window) {
        return new Loaded(aggregate("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM %s) / %d) AS BIGINT) AS bucket,
                       COUNT(*) AS ok,
                       0 AS bad,
                       COUNT(*) AS items,
                       0 AS ok_s,
                       0 AS bad_s
                FROM %s
                WHERE %s >= ? AND %s < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM %s) / %d) AS BIGINT)
                """.formatted(column, window.size(), table, column, column, column, window.size()), window),
                List.of(), false, Map.of(), List.of());
    }

    private void mergeFailures(Map<Long, Tally> buckets, Window window, String job) {
        jdbc.query("""
                SELECT CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT) AS bucket,
                       COUNT(*) AS n,
                       COALESCE(SUM(elapsed_ms), 0) / 1000.0 AS seconds
                FROM cluster.fact_job_run
                WHERE job = ? AND status = 'FAILED' AND started_at >= ? AND started_at < ?
                GROUP BY CAST(FLOOR(EXTRACT(EPOCH FROM started_at) / %d) AS BIGINT)
                """.formatted(window.size(), window.size()), rs -> {
            long key = rs.getLong("bucket");
            Tally tally = buckets.computeIfAbsent(key, ignored -> new Tally());
            tally.bad += rs.getLong("n");
            tally.badSeconds += rs.getDouble("seconds");
        }, job, Rates.ts(window.start()), Rates.ts(window.end()));
    }

    private Map<Long, Tally> aggregate(String sql, Window window) {
        Map<Long, Tally> buckets = new HashMap<>();
        jdbc.query(sql, rs -> {
            Tally tally = new Tally();
            tally.ok = rs.getLong("ok");
            tally.bad = rs.getLong("bad");
            tally.items = rs.getLong("items");
            tally.okSeconds = rs.getDouble("ok_s");
            tally.badSeconds = rs.getDouble("bad_s");
            buckets.put(rs.getLong("bucket"), tally);
        }, Rates.ts(window.start()), Rates.ts(window.end()));
        return buckets;
    }

    private long count(String sql, Window window) {
        Long value = jdbc.queryForObject(sql, Long.class, Rates.ts(window.start()), Rates.ts(window.end()));
        return value == null ? 0L : value;
    }

    private List<ManagementJobDto> collectionJobs() {
        return jdbc.query("""
                SELECT run_key, status, started_at, finished_at, failure_code,
                       (EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at)) * 1000 AS ms
                FROM ingest.fact_ingestion_run
                ORDER BY started_at DESC, run_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> {
            Double ms = Rates.nullableDouble(rs, "ms");
            return new ManagementJobDto(Long.toString(rs.getLong("run_key")), rs.getString("status"),
                    Rates.iso(Rates.instant(rs, "started_at")), Rates.iso(Rates.instant(rs, "finished_at")),
                    ms == null ? null : Math.round(ms), null, rs.getString("failure_code"), null);
        });
    }

    private List<ManagementJobDto> groupingJobs() {
        List<ManagementJobDto> jobs = new ArrayList<>(jdbc.query("""
                SELECT run_key, started_at, elapsed_ms, articles_seen FROM cluster.fact_run
                ORDER BY started_at DESC, run_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> new ManagementJobDto("pass-" + rs.getLong("run_key"), "SUCCEEDED",
                Rates.iso(Rates.instant(rs, "started_at")), null, Rates.nullableLong(rs, "elapsed_ms"), null, null, null)));
        jobs.addAll(jdbc.query("""
                SELECT job_key, status, started_at, finished_at, elapsed_ms, error_code
                FROM cluster.fact_job_run
                WHERE job = ?
                ORDER BY started_at DESC, job_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> new ManagementJobDto(Long.toString(rs.getLong("job_key")), rs.getString("status"),
                Rates.iso(Rates.instant(rs, "started_at")), Rates.iso(Rates.instant(rs, "finished_at")),
                Rates.nullableLong(rs, "elapsed_ms"), null, rs.getString("error_code"), null), JobRecorder.GROUPING));
        jobs.sort((left, right) -> String.valueOf(right.startedAt()).compareTo(String.valueOf(left.startedAt())));
        return jobs.size() > 20 ? jobs.subList(0, 20) : jobs;
    }

    private String collectionConfig() {
        return "Ingest " + (flags.isIngest() ? "on" : "off") + ". Poll " + poll + ". Lease " + lease
                + ". A run that finds no new articles still counts as a success.";
    }

    private static boolean unsupported(String code, String metric) {
        if ("latency".equals(metric) && ("EMBEDDING".equals(code) || "COVERAGE".equals(code) || "PUBLISHING".equals(code))) {
            return true;
        }
        if ("availability".equals(metric) && !"COLLECTION".equals(code) && !"GROUPING".equals(code)) {
            return true;
        }
        return ("failed".equals(metric) || "error_rate".equals(metric))
                && ("COVERAGE".equals(code) || "PUBLISHING".equals(code));
    }

    private static String unsupportedNote(String code, String metric) {
        if ("latency".equals(metric)) {
            return "EMBEDDING".equals(code)
                    ? "Duration is recorded on the grouping pass."
                    : "Duration is not recorded for this step.";
        }
        if ("availability".equals(metric)) {
            return "Availability is not measured over time for this step.";
        }
        return "Failures are not recorded for this step.";
    }

    private static String unknownNote(String code) {
        return switch (code) {
            case "PROCESSING", "EMBEDDING" -> "Measured with article grouping, not as its own timeline.";
            case "COVERAGE" -> "Coverage calculations are not stored as a status history.";
            case "PUBLISHING" -> "Publishing is not stored as a status history.";
            case "LIVE_UPDATES" -> "Live updates are not stored over time.";
            default -> "Database checks are not stored over time.";
        };
    }

    private static Double value(String metric, Tally tally, List<Long> samples, boolean capped) {
        if ("latency".equals(metric)) {
            if (capped || samples == null || samples.size() < HealthRules.MIN_PERCENTILE_SAMPLE) {
                return null;
            }
            return HealthRules.percentiles(samples).p95();
        }
        if (tally == null || tally.ok + tally.bad == 0 && tally.items == 0) {
            return null;
        }
        return switch (metric) {
            case "succeeded" -> (double) tally.ok;
            case "failed" -> (double) tally.bad;
            case "throughput" -> (double) tally.items;
            case "error_rate" -> Rates.ratio(tally.bad, tally.ok + tally.bad);
            case "availability" -> Rates.ratio(Math.round(tally.okSeconds), Math.round(tally.okSeconds + tally.badSeconds));
            default -> null;
        };
    }

    private static Double headline(String metric, long ok, long bad, long items, double okSeconds, double badSeconds,
            HealthRules.Percentiles percentiles) {
        return switch (metric) {
            case "succeeded" -> ok + bad == 0 && items == 0 ? null : (double) ok;
            case "failed" -> ok + bad == 0 ? null : (double) bad;
            case "throughput" -> ok + bad == 0 && items == 0 ? null : (double) items;
            case "error_rate" -> Rates.ratio(bad, ok + bad);
            case "latency" -> percentiles.p95();
            case "availability" -> okSeconds + badSeconds <= 0 ? null : Rates.ratio(okSeconds, okSeconds + badSeconds);
            default -> null;
        };
    }

    private static String note(Window window, boolean capped, String metric, HealthRules.Percentiles percentiles) {
        List<String> notes = new ArrayList<>();
        if (window.clipped()) {
            notes.add("Showing the last 180 days.");
        }
        notes.add("Taken from stored runs.");
        if ("latency".equals(metric) && capped) {
            notes.add("This range has more than 20,000 measurements, so percentiles are not shown.");
        } else if ("latency".equals(metric) && percentiles.sample() < HealthRules.MIN_PERCENTILE_SAMPLE) {
            notes.add("Fewer than 20 measurements, so percentiles are not shown.");
        } else if ("latency".equals(metric)) {
            notes.add("A point is drawn when that period has at least 20 measurements. The figures use the whole range.");
        }
        return String.join(" ", notes);
    }

    private ManagementHealthSeriesDto blank(String service, String metric, Window window, String unit, String note) {
        List<ManagementPointDto> points = new ArrayList<>();
        for (Instant at : buckets(window)) {
            points.add(point(at, null));
        }
        return new ManagementHealthSeriesDto(service, metric, window.key(), unit,
                window.size() >= DAY ? "DAY" : "HOUR", points, points, null, null, null, null, null, null, 0,
                note, List.of());
    }

    private static ManagementPointDto point(Instant at, Double value) {
        return new ManagementPointDto(Rates.iso(at), Rates.finite(value), null, null, true);
    }

    private static long previousKey(Window window, int index) {
        return window.start().minus(window.span()).plusSeconds(window.size() * index).getEpochSecond() / window.size();
    }

    private static List<Instant> buckets(Window window) {
        List<Instant> starts = new ArrayList<>();
        for (Instant at = window.start(); at.isBefore(window.end()); at = at.plusSeconds(window.size())) {
            starts.add(at);
        }
        return starts;
    }

    private static Window previous(Window window) {
        return new Window(window.key(), window.start().minus(window.span()), window.start(), window.size(), false);
    }

    private static Window window(String range, Instant now) {
        String key = range == null || range.isBlank() ? "24h" : range.trim().toLowerCase(Locale.ROOT);
        long size;
        Duration span;
        boolean clipped = false;
        switch (key) {
            case "1h" -> {
                size = FIVE_MINUTES;
                span = Duration.ofHours(1);
            }
            case "24h" -> {
                size = HOUR;
                span = Duration.ofHours(24);
            }
            case "7d" -> {
                size = HOUR;
                span = Duration.ofDays(7);
            }
            case "30d" -> {
                size = DAY;
                span = Duration.ofDays(30);
            }
            case "90d" -> {
                size = DAY;
                span = Duration.ofDays(90);
            }
            case "all" -> {
                size = DAY;
                span = Duration.ofDays(180);
                clipped = true;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        Instant end = floor(now, size).plusSeconds(size);
        return new Window(key, end.minus(span), end, size, clipped);
    }

    private static Instant floor(Instant at, long size) {
        return Instant.ofEpochSecond(Math.floorDiv(at.getEpochSecond(), size) * size);
    }

    private static String normalize(String service) {
        if (service == null || service.isBlank()) {
            return "COLLECTION";
        }
        return service.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean known(String metric) {
        return switch (metric) {
            case "succeeded", "failed", "throughput", "error_rate", "latency", "availability" -> true;
            default -> false;
        };
    }

    private static String unit(String metric) {
        return switch (metric) {
            case "error_rate", "availability" -> "RATIO";
            case "latency" -> "MILLISECONDS";
            default -> "COUNT";
        };
    }

    private record Window(String key, Instant start, Instant end, long size, boolean clipped) {
        Duration span() {
            return Duration.between(start, end);
        }
    }

    private static final class Tally {
        private long ok;
        private long bad;
        private long items;
        private double okSeconds;
        private double badSeconds;
    }

    private record Loaded(
            Map<Long, Tally> buckets,
            List<Long> samples,
            boolean capped,
            Map<Long, List<Long>> bucketSamples,
            List<ManagementHealthMarkerDto> markers) {
    }
}
