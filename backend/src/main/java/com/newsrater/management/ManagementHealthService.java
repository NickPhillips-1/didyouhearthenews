package com.newsrater.management;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterWatchService;
import com.newsrater.cluster.Embedder;
import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementHealthDto;
import com.newsrater.dto.ManagementHealthSummaryDto;
import com.newsrater.dto.ManagementInfraDto;
import com.newsrater.dto.ManagementProcessDto;
import com.newsrater.dto.ManagementProcessErrorDto;
import com.newsrater.dto.ManagementReviewQueueDto;
import com.newsrater.ingest.IngestSettings;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * System health. Each step is checked in the order paused, failed, delayed, running, waiting, working.
 * Counts cover the last 24 hours unless the row says otherwise. A null count was not recorded. A zero
 * was measured. Raw codes stay in {@code technical}.
 */
@Service
public class ManagementHealthService {

    private final JdbcTemplate jdbc;
    private final FeatureFlags flags;
    private final ManagementSourceService sources;
    private final ManagementIndex index;
    private final ClusterWatchService watch;
    private final ClusterPipeline pipeline;
    private final ManagementEvents events;
    private final HealthIncidentService incidents;
    private final Duration poll;
    private final Duration lease;

    public ManagementHealthService(
            JdbcTemplate jdbc,
            FeatureFlags flags,
            ManagementSourceService sources,
            ManagementIndex index,
            ClusterWatchService watch,
            ClusterPipeline pipeline,
            ManagementEvents events,
            HealthIncidentService incidents,
            IngestSettings ingest,
            @Value("${news-rater.ingest.poll-delay:60000}") long pollDelayMs) {
        this.jdbc = jdbc;
        this.flags = flags;
        this.sources = sources;
        this.index = index;
        this.watch = watch;
        this.pipeline = pipeline;
        this.events = events;
        this.incidents = incidents;
        this.poll = Duration.ofMillis(pollDelayMs <= 0 ? 60000 : pollDelayMs);
        this.lease = ingest.getLeaseFor() == null ? Duration.ofMinutes(5) : ingest.getLeaseFor();
    }

    public ManagementHealthDto health() {
        Instant now = Instant.now();
        Instant dayAgo = now.minus(Duration.ofHours(24));
        Duration uptime = Duration.ofMillis(Math.max(0L, now.toEpochMilli()
                - ManagementFactory.getRuntimeMXBean().getStartTime()));
        List<ManagementProcessDto> processes = new ArrayList<>();
        ManagementProcessDto collection = collection(now, dayAgo);
        ManagementProcessDto grouping = grouping(now, dayAgo, uptime);
        ManagementProcessDto embedded = embedding(dayAgo, grouping);
        processes.add(collection);
        processes.add(processing(now, dayAgo, grouping));
        processes.add(embedded);
        processes.add(grouping);
        processes.add(coverage(now, dayAgo));
        processes.add(publishing(now, dayAgo));
        processes.add(live(now));
        ManagementProcessDto database = database(now);
        processes.add(database);
        boolean checksFresh = "WORKING".equals(database.status()) || "DELAYED".equals(database.status());
        return new ManagementHealthDto(
                Rates.iso(now),
                processes,
                summarize(processes, now, checksFresh),
                review(now),
                incidents.present(processes, now),
                infrastructure(now, uptime, database, embedded, collection));
    }

    private ManagementProcessDto collection(Instant now, Instant dayAgo) {
        List<ManagementSourceService.Feed> collecting = new ArrayList<>();
        for (ManagementSourceService.Publisher publisher : sources.publishers(now)) {
            for (ManagementSourceService.Feed feed : publisher.feeds) {
                if (feed.approved() && feed.enabled()) {
                    collecting.add(feed);
                }
            }
        }
        long[] counts = new long[2];
        jdbc.query("""
                SELECT status, COUNT(*) AS n
                FROM ingest.fact_ingestion_run
                WHERE finished_at >= ?
                GROUP BY status
                """, rs -> {
            if ("SUCCEEDED".equals(rs.getString("status"))) {
                counts[0] = rs.getLong("n");
            } else if ("FAILED".equals(rs.getString("status"))) {
                counts[1] = rs.getLong("n");
            }
        }, Rates.ts(dayAgo));
        Double seconds = jdbc.queryForObject("""
                SELECT AVG(EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at))
                FROM ingest.fact_ingestion_run WHERE finished_at >= ? AND started_at IS NOT NULL
                """, Double.class, Rates.ts(dayAgo));
        Long average = seconds == null ? null : Math.round(seconds * 1000);
        Long lastDuration = jdbc.query("""
                SELECT (EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at)) * 1000 AS ms
                FROM ingest.fact_ingestion_run
                WHERE status = 'SUCCEEDED' AND finished_at IS NOT NULL AND started_at IS NOT NULL
                ORDER BY finished_at DESC
                FETCH FIRST 1 ROW ONLY
                """, rs -> rs.next() ? round(rs.getDouble("ms"), rs.wasNull()) : null);
        List<ManagementProcessErrorDto> errors = jdbc.query("""
                SELECT run_key, source_code, finished_at, failure_code FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED'
                ORDER BY finished_at DESC, run_key DESC
                FETCH FIRST 5 ROWS ONLY
                """, (rs, row) -> new ManagementProcessErrorDto(
                Rates.iso(Rates.instant(rs, "finished_at")),
                rs.getString("source_code"),
                rs.getString("failure_code"),
                "run_key=" + rs.getLong("run_key") + "; log: ingest.fetch.fail run_key=" + rs.getLong("run_key")));
        int newestFailed = 0;
        boolean twice = false;
        boolean stale = false;
        long running = 0;
        boolean anyRun = false;
        Instant lastSuccess = null;
        List<String> failing = new ArrayList<>();
        for (ManagementSourceService.Feed feed : collecting) {
            anyRun |= feed.lastStatus() != null;
            if (feed.running()) {
                running++;
            }
            lastSuccess = ManagementIndex.latest(lastSuccess, feed.lastSuccess());
            if ("FAILED".equals(feed.lastStatus())) {
                newestFailed++;
            }
            if ("FAILED".equals(feed.lastStatus()) && "FAILED".equals(feed.previousStatus())) {
                twice = true;
                failing.add(feed.code());
            }
            if (feed.lastStatus() != null && (feed.lastSuccess() == null
                    || feed.lastSuccess().isBefore(now.minus(poll.multipliedBy(3))))) {
                stale = true;
            }
        }
        String status;
        if (!flags.isIngest()) {
            status = "PAUSED";
        } else if (!collecting.isEmpty() && newestFailed * 2 >= collecting.size() && newestFailed > 0) {
            status = "FAILED";
        } else if (twice || stale) {
            status = "DELAYED";
        } else if (running > 0) {
            status = "RUNNING";
        } else if (collecting.isEmpty() || !anyRun) {
            status = "WAITING_FOR_DATA";
        } else {
            status = "WORKING";
        }
        String technical = "collecting_feeds=" + collecting.size() + "; newest_run_failed=" + newestFailed
                + "; failing_twice=" + String.join(",", failing) + "; poll_delay=" + poll + "; lease=" + lease
                + "; request_timeout=PT10S";
        String reason = switch (status) {
            case "PAUSED" -> "Article collection is turned off.";
            case "FAILED" -> "Most recent collection attempts failed.";
            case "DELAYED" -> twice
                    ? "The same source failed twice in a row."
                    : "A source has not finished within the expected schedule.";
            case "RUNNING" -> "A collection is in progress.";
            case "WAITING_FOR_DATA" -> "No source has been collected yet.";
            default -> "Sources are being collected on schedule.";
        };
        return row("COLLECTION", status, reason, lastSuccess, counts[0], counts[1], null, average, errors,
                technical, null, lastDuration, running, "24H", "runs", true, now);
    }

    private ManagementProcessDto grouping(Instant now, Instant dayAgo, Duration uptime) {
        Object[] runs = jdbc.queryForObject("""
                SELECT COUNT(*) AS n, AVG(elapsed_ms) AS average_ms,
                       (SELECT MAX(started_at) FROM cluster.fact_run) AS last_pass,
                       (SELECT COUNT(*) FROM cluster.fact_run) AS ever
                FROM cluster.fact_run WHERE started_at >= ?
                """, (rs, row) -> new Object[] {
                rs.getLong("n"), Rates.nullableDouble(rs, "average_ms"), Rates.instant(rs, "last_pass"), rs.getLong("ever")},
                Rates.ts(dayAgo));
        Long lastDuration = jdbc.query("""
                SELECT elapsed_ms FROM cluster.fact_run ORDER BY started_at DESC FETCH FIRST 1 ROW ONLY
                """, rs -> rs.next() ? Rates.nullableLong(rs, "elapsed_ms") : null);
        List<ManagementProcessErrorDto> errors = jobErrors(JobRecorder.GROUPING);
        long failed = jobFailures(JobRecorder.GROUPING, dayAgo);
        Instant lastPass = (Instant) runs[2];
        Instant lastFailure = errors.isEmpty() ? null : Instant.parse(errors.get(0).at());
        ClusterWatchService.Lag lag = watch.lag();
        String status;
        if (!flags.isCluster()) {
            status = "PAUSED";
        } else if ((lastFailure != null && lastFailure.isAfter(now.minus(poll.multipliedBy(3)))
                && (lastPass == null || !lastPass.isAfter(lastFailure)))
                || (uptime.compareTo(poll.multipliedBy(10)) > 0
                    && (lastPass == null || lastPass.isBefore(now.minus(poll.multipliedBy(10)))))) {
            status = "FAILED";
        } else if (lag.alert() || (uptime.compareTo(poll.multipliedBy(3)) > 0
                && (lastPass == null || lastPass.isBefore(now.minus(poll.multipliedBy(3)))))) {
            status = "DELAYED";
        } else if (pipeline.running()) {
            status = "RUNNING";
        } else if ((long) runs[3] == 0) {
            status = "WAITING_FOR_DATA";
        } else {
            status = "WORKING";
        }
        Double average = (Double) runs[1];
        String technical = "passes_ever=" + runs[3] + "; oldest_wait_ms=" + lag.oldestLagMs() + "; lag_alert=" + lag.alert()
                + "; poll_delay=" + poll + "; log: cluster.run, cluster.hook.fail, cluster.poll.fail";
        String reason = switch (status) {
            case "PAUSED" -> "Article grouping is turned off.";
            case "FAILED" -> "The grouping pass has not completed.";
            case "DELAYED" -> lag.alert()
                    ? "Articles are waiting longer than they should."
                    : "The grouping pass is behind schedule.";
            case "RUNNING" -> "A grouping pass is running.";
            case "WAITING_FOR_DATA" -> "No grouping pass has run yet.";
            default -> "Grouping passes are running on schedule.";
        };
        Long waiting = (long) lag.unlabeled();
        Long oldest = waiting > 0 && lag.oldestLagMs() > 0 ? lag.oldestLagMs() : null;
        return row("GROUPING", status, reason, lastPass, (long) runs[0], failed, waiting,
                average == null ? null : Math.round(average), errors, technical, oldest, lastDuration,
                pipeline.running() ? 1L : 0L, "24H", "passes", true, now);
    }

    private ManagementProcessDto processing(Instant now, Instant dayAgo, ManagementProcessDto grouping) {
        long decided = count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE') AND occurred_at >= ?
                """, Rates.ts(dayAgo));
        long failures = count("""
                SELECT COUNT(*) FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.state = 'UNPUBLISHABLE' AND a.inserted_at >= ?
                """, Rates.ts(dayAgo)) + blankVectors(dayAgo);
        Double decisionMs = jdbc.queryForObject("""
                SELECT AVG(elapsed_ms) FROM cluster.fact_trace WHERE rank_no = 0 AND occurred_at >= ?
                """, Double.class, Rates.ts(dayAgo));
        Long lastDuration = jdbc.query("""
                SELECT elapsed_ms FROM cluster.fact_trace
                WHERE rank_no = 0 ORDER BY occurred_at DESC FETCH FIRST 1 ROW ONLY
                """, rs -> rs.next() ? Rates.nullableLong(rs, "elapsed_ms") : null);
        String schedule = grouping.status();
        String status = HealthRules.ratioStatus(schedule, decided, failures);
        String reason;
        if ("FAILED".equals(status) && !"FAILED".equals(schedule)) {
            reason = "Too many headlines could not be read.";
        } else if ("DELAYED".equals(status) && "WORKING".equals(schedule)) {
            reason = "A few headlines could not be read.";
        } else {
            reason = switch (status) {
                case "PAUSED" -> "Article processing is paused with grouping.";
                case "FAILED" -> "The grouping pass has not completed.";
                case "DELAYED" -> "The grouping pass is behind.";
                case "RUNNING" -> "Headlines are being read.";
                case "WAITING_FOR_DATA" -> "No headlines have been read yet.";
                default -> "Headlines are being read on schedule.";
            };
        }
        return row("PROCESSING", status, reason, grouping.lastSuccessAt() == null ? null : Instant.parse(grouping.lastSuccessAt()),
                decided, failures, null, decisionMs == null ? null : Math.round(decisionMs), List.of(),
                "unpublishable_or_blank=" + failures + "; decisions=" + decided + "; threshold=0.01; same_pass=grouping",
                null, lastDuration, null, "24H", "decisions", false, now);
    }

    private ManagementProcessDto embedding(Instant dayAgo, ManagementProcessDto grouping) {
        long[] totals = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0) AS seen,
                       COALESCE(SUM(CAST(cache_hits AS BIGINT)), 0) AS hits
                FROM cluster.fact_run WHERE started_at >= ?
                """, (rs, row) -> new long[] {rs.getLong("seen"), rs.getLong("hits")}, Rates.ts(dayAgo));
        long blank = blankVectors(dayAgo);
        long seen = totals[0];
        String schedule = grouping.status();
        String status = schedule;
        if (!"PAUSED".equals(schedule) && seen >= HealthRules.MIN_RATIO_SAMPLE && blank > seen * 0.01) {
            status = "FAILED";
        } else if (!"PAUSED".equals(schedule) && blank > 0 && seen < HealthRules.MIN_RATIO_SAMPLE
                && ("WORKING".equals(schedule) || "RUNNING".equals(schedule))) {
            status = "DELAYED";
        }
        String reason = switch (status) {
            case "PAUSED" -> "Embedding runs in the grouping pass, which is paused.";
            case "FAILED" -> "FAILED".equals(schedule)
                    ? "The grouping pass has not completed."
                    : "Too many headlines had an empty fingerprint.";
            case "DELAYED" -> "WORKING".equals(schedule) || "RUNNING".equals(schedule)
                    ? "A few headlines had an empty fingerprint."
                    : "The grouping pass is behind.";
            case "WAITING_FOR_DATA" -> "No headlines have been fingerprinted yet.";
            case "RUNNING" -> "Headlines are being fingerprinted.";
            default -> "Headlines are fingerprinted during grouping.";
        };
        Double rate = seen <= 0 ? null : Rates.ratio(Math.min(blank, seen), seen);
        Instant last = grouping.lastSuccessAt() == null ? null : Instant.parse(grouping.lastSuccessAt());
        ManagementProcessDto built = row("EMBEDDING", status, reason, last, seen, blank, null, null, List.of(),
                "embedder=" + Embedder.VERSION + "; cache_hits=" + totals[1] + "; runs_locally=true; same_pass=grouping",
                null, null, null, "24H", "articles", false, Instant.now());
        return new ManagementProcessDto(built.code(), built.status(), built.lastSuccessAt(), built.completed(),
                built.failed(), built.waiting(), built.averageMs(), built.recentErrors(), built.technical(),
                built.reason(), built.oldestPendingMs(), built.lastDurationMs(), built.lastCheckedAt(), rate,
                built.inProgress(), built.window(), built.countUnit(), built.critical());
    }

    private ManagementProcessDto coverage(Instant now, Instant dayAgo) {
        String status;
        String technical;
        try {
            ManagementIndex.Snapshot snapshot = index.snapshot();
            snapshot.siteCoverage();
            long stale = count("""
                    SELECT COUNT(*) FROM cluster.dim_event e
                    WHERE e.story_key IS NOT NULL
                      AND e.member_version > COALESCE((
                          SELECT MAX(d.member_version) FROM cluster.fact_distribution d WHERE d.event_key = e.event_key), -1)
                      AND COALESCE((SELECT MAX(x.occurred_at) FROM cluster.fact_audit x
                                     WHERE x.event_key = e.event_key AND x.action = 'BRIEFING'), e.opened_at) < ?
                    """, Rates.ts(now.minus(Duration.ofMinutes(10))));
            status = snapshot.published().isEmpty() ? "WAITING_FOR_DATA" : stale > 0 ? "DELAYED" : "WORKING";
            technical = "computed_on_read=true; stories_without_history_row=" + stale;
        } catch (RuntimeException ex) {
            status = "FAILED";
            technical = "error=" + JobRecorder.code(ex);
        }
        long written = count("SELECT COUNT(*) FROM cluster.fact_distribution WHERE occurred_at >= ?", Rates.ts(dayAgo));
        Instant last = jdbc.query("SELECT MAX(occurred_at) AS last_at FROM cluster.fact_distribution",
                rs -> rs.next() ? Rates.instant(rs, "last_at") : null);
        String reason = switch (status) {
            case "FAILED" -> "Political coverage could not be calculated.";
            case "DELAYED" -> "Some stories are waiting for an updated coverage calculation.";
            case "WAITING_FOR_DATA" -> "No published story has coverage yet.";
            default -> "Coverage is calculated as stories are published.";
        };
        return row("COVERAGE", status, reason, last, written, null, null, null, List.of(), technical,
                null, null, null, "24H", "stories", false, now);
    }

    private ManagementProcessDto publishing(Instant now, Instant dayAgo) {
        long held = count("""
                SELECT COUNT(*) FROM cluster.dim_event e
                WHERE e.story_key IS NULL AND e.opened_at < ?
                  AND EXISTS (
                      SELECT 1 FROM cluster.fact_membership m
                      JOIN ingest.dim_article a ON a.article_key = m.article_key
                      JOIN ingest.fact_article f ON f.article_key = m.article_key
                      WHERE m.event_key = e.event_key AND m.state = 'APPROVED' AND m.duplicate_of IS NULL
                        AND f.headline IS NOT NULL AND a.canonical_url IS NOT NULL
                        AND EXISTS (SELECT 1 FROM ingest.dim_source s
                                     WHERE s.publisher_code = a.publisher_code AND s.is_current = TRUE
                                       AND s.approved = TRUE AND s.enabled = TRUE))
                """, Rates.ts(now.minus(poll.multipliedBy(3))));
        Instant oldestHeld = held == 0 ? null : jdbc.query("""
                SELECT MIN(e.opened_at) AS oldest FROM cluster.dim_event e
                WHERE e.story_key IS NULL AND e.opened_at < ?
                  AND EXISTS (
                      SELECT 1 FROM cluster.fact_membership m
                      JOIN ingest.dim_article a ON a.article_key = m.article_key
                      JOIN ingest.fact_article f ON f.article_key = m.article_key
                      WHERE m.event_key = e.event_key AND m.state = 'APPROVED' AND m.duplicate_of IS NULL
                        AND f.headline IS NOT NULL AND a.canonical_url IS NOT NULL
                        AND EXISTS (SELECT 1 FROM ingest.dim_source s
                                     WHERE s.publisher_code = a.publisher_code AND s.is_current = TRUE
                                       AND s.approved = TRUE AND s.enabled = TRUE))
                """, rs -> rs.next() ? Rates.instant(rs, "oldest") : null, Rates.ts(now.minus(poll.multipliedBy(3))));
        long published = count("""
                SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'BRIEFING' AND occurred_at >= ?
                """, Rates.ts(dayAgo));
        Instant last = jdbc.query("SELECT MAX(occurred_at) AS last_at FROM cluster.fact_audit WHERE action = 'BRIEFING'",
                rs -> rs.next() ? Rates.instant(rs, "last_at") : null);
        long events = count("SELECT COUNT(*) FROM cluster.dim_event");
        String status = !flags.isCluster() ? "PAUSED" : held > 0 ? "DELAYED" : events == 0 ? "WAITING_FOR_DATA" : "WORKING";
        String reason = switch (status) {
            case "PAUSED" -> "Publishing is turned off with grouping.";
            case "DELAYED" -> "Stories are ready and have not been published yet.";
            case "WAITING_FOR_DATA" -> "Nothing has been published yet.";
            default -> "Stories are being published.";
        };
        Long oldest = oldestHeld == null ? null : Math.max(0L, Duration.between(oldestHeld, now).toMillis());
        if (oldest != null && oldest == 0L) {
            oldest = null;
        }
        return row("PUBLISHING", status, reason, last, published, null, held, null, List.of(),
                "groups_waiting_for_a_story=" + held, oldest, null, null, "24H", "stories", true, now);
    }

    private ManagementProcessDto live(Instant now) {
        ManagementEvents.Stats stats = events.stats();
        boolean recentFailure = stats.lastFailed() != null && stats.lastFailed().isAfter(now.minus(Duration.ofMinutes(5)));
        boolean noneSince = stats.lastSent() == null || stats.lastSent().isBefore(stats.lastFailed() == null
                ? Instant.EPOCH : stats.lastFailed());
        String status = recentFailure && noneSince && stats.connections() == 0 ? "FAILED"
                : stats.sent() == 0 ? "WAITING_FOR_DATA" : "WORKING";
        String reason = switch (status) {
            case "FAILED" -> "Live updates stopped after a failure.";
            case "WAITING_FOR_DATA" -> "No live update has been sent yet.";
            default -> "Live updates are being sent.";
        };
        return row("LIVE_UPDATES", status, reason, stats.lastSent(), stats.sent(), stats.failed(), null, null,
                List.of(), "open_connections=" + stats.connections() + "; counts_since_start=true", null, null,
                (long) stats.connections(), "SINCE_START", "updates", false, now);
    }

    private ManagementProcessDto database(Instant now) {
        long started = System.nanoTime();
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            long elapsed = (System.nanoTime() - started) / 1_000_000L;
            String status = elapsed > 1000 ? "DELAYED" : "WORKING";
            String reason = "DELAYED".equals(status) ? "The database answered slowly." : "The database answered.";
            return row("DATABASE", status, reason, now, null, null, null, null, List.of(),
                    "select_1_ms=" + elapsed, null, elapsed, null, "POINT", null, true, now);
        } catch (RuntimeException ex) {
            return row("DATABASE", "FAILED", "The database did not answer.", null, null, null, null, null,
                    List.of(new ManagementProcessErrorDto(Rates.iso(now), "database", JobRecorder.code(ex), null)),
                    "error=" + JobRecorder.code(ex), null, null, null, "POINT", null, true, now);
        }
    }

    private ManagementHealthSummaryDto summarize(List<ManagementProcessDto> processes, Instant now, boolean checksFresh) {
        int healthy = 0;
        int degraded = 0;
        int failed = 0;
        int unknown = 0;
        int paused = 0;
        Long failedJobs = null;
        Long pending = null;
        List<HealthRules.Signal> signals = new ArrayList<>();
        for (ManagementProcessDto process : processes) {
            signals.add(new HealthRules.Signal(process.code(), process.status(), process.critical()));
            switch (process.status()) {
                case "WORKING", "RUNNING", "WAITING_FOR_DATA" -> healthy++;
                case "DELAYED" -> degraded++;
                case "FAILED" -> failed++;
                case "PAUSED" -> paused++;
                default -> unknown++;
            }
            if (process.failed() != null) {
                failedJobs = (failedJobs == null ? 0 : failedJobs) + process.failed();
            }
            if (process.waiting() != null) {
                pending = (pending == null ? 0 : pending) + process.waiting();
            }
        }
        String status = HealthRules.overall(signals, checksFresh);
        return new ManagementHealthSummaryDto(status, reason(status, processes), healthy, degraded, failed, unknown,
                paused, failedJobs, pending, checksFresh ? Rates.iso(now) : null, checksFresh);
    }

    private ManagementReviewQueueDto review(Instant now) {
        long waiting = count("SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'PENDING'");
        Instant oldest = jdbc.query("""
                SELECT MIN(a.inserted_at) AS oldest
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.state = 'PENDING'
                """, rs -> rs.next() ? Rates.instant(rs, "oldest") : null);
        Long age = oldest == null ? null : Math.max(0L, Duration.between(oldest, now).toMillis());
        if (waiting == 0 || age == null || age == 0L) {
            age = waiting == 0 ? null : age;
        }
        return new ManagementReviewQueueDto(waiting, waiting == 0 ? null : age);
    }

    private List<ManagementInfraDto> infrastructure(
            Instant now, Duration uptime, ManagementProcessDto database, ManagementProcessDto embedding,
            ManagementProcessDto collection) {
        List<ManagementInfraDto> rows = new ArrayList<>();
        rows.add(new ManagementInfraDto("Management API", "WORKING", "Responding",
                "Response time is not recorded.", Rates.iso(now)));
        String probe = database.lastDurationMs() == null ? "No response" : database.lastDurationMs() + " ms";
        rows.add(new ManagementInfraDto("Database", database.status(), probe,
                "A single connectivity check, not an average of reader queries.", database.lastCheckedAt()));
        rows.add(new ManagementInfraDto("This process", "WORKING", uptimeText(uptime),
                "Collection and grouping run in this process.", Rates.iso(now)));
        String cpu = cpuText();
        rows.add(new ManagementInfraDto("Processor", null, cpu == null ? "Not recorded" : cpu,
                cpu == null ? "This runtime did not report a reading." : "A single reading. History is not stored.",
                cpu == null ? null : Rates.iso(now)));
        rows.add(memory());
        rows.add(job("Measurement job", JobRecorder.MONITORING));
        rows.add(job("Daily review draw", JobRecorder.EVALUATION_SAMPLE));
        rows.add(job("Benchmark replay", JobRecorder.BENCHMARK));
        rows.add(new ManagementInfraDto("Headline fingerprints", embedding.status(),
                "Local, " + Embedder.VERSION, "There is no separate embedding service.", embedding.lastSuccessAt()));
        rows.add(new ManagementInfraDto("News sources", collection.status(), collection.reason(),
                "Each source is listed on News sources.", collection.lastSuccessAt()));
        return rows;
    }

    private ManagementInfraDto memory() {
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        long used = heap.getUsed();
        long max = heap.getMax();
        String text = max > 0 ? bytes(used) + " of " + bytes(max) : bytes(used) + " in use";
        String detail = max > 0 ? "Heap in this process." : "The maximum heap is not reported.";
        return new ManagementInfraDto("Memory", null, text, detail, null);
    }

    private ManagementInfraDto job(String label, String job) {
        return jdbc.query("""
                SELECT status, started_at FROM cluster.fact_job_run
                WHERE job = ?
                ORDER BY started_at DESC, job_key DESC
                FETCH FIRST 1 ROW ONLY
                """, rs -> {
            if (!rs.next()) {
                return new ManagementInfraDto(label, null, "Not recorded", "No run has been stored.", null);
            }
            String status = rs.getString("status");
            String mapped = "FAILED".equals(status) ? "FAILED" : "SUCCEEDED".equals(status) ? "WORKING" : "RUNNING";
            String text = "FAILED".equals(status) ? "Failed" : "SUCCEEDED".equals(status) ? "Completed" : "Running";
            return new ManagementInfraDto(label, mapped, text, "Scheduled in this process.",
                    Rates.iso(Rates.instant(rs, "started_at")));
        }, job);
    }

    private ManagementProcessDto row(
            String code, String status, String reason, Instant lastSuccess, Long completed, Long failed,
            Long waiting, Long averageMs, List<ManagementProcessErrorDto> errors, String technical,
            Long oldestPendingMs, Long lastDurationMs, Long inProgress, String window, String countUnit,
            boolean critical, Instant checked) {
        return new ManagementProcessDto(code, status, Rates.iso(lastSuccess), completed, failed, waiting, averageMs,
                errors == null ? List.of() : errors, technical, reason, oldestPendingMs, lastDurationMs,
                Rates.iso(checked), HealthRules.errorRate(completed, failed), inProgress, window, countUnit, critical);
    }

    private List<ManagementProcessErrorDto> jobErrors(String job) {
        return jdbc.query("""
                SELECT job_key, started_at, error_code FROM cluster.fact_job_run
                WHERE job = ? AND status = 'FAILED'
                ORDER BY started_at DESC, job_key DESC
                FETCH FIRST 5 ROWS ONLY
                """, (rs, row) -> new ManagementProcessErrorDto(
                Rates.iso(Rates.instant(rs, "started_at")), job, rs.getString("error_code"),
                "job_key=" + rs.getLong("job_key")), job);
    }

    private long jobFailures(String job, Instant since) {
        return count("SELECT COUNT(*) FROM cluster.fact_job_run WHERE job = ? AND status = 'FAILED' AND started_at >= ?",
                job, Rates.ts(since));
    }

    private long blankVectors(Instant since) {
        return count("""
                SELECT COUNT(*) FROM cluster.fact_feature f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                WHERE TRIM(f.normalized_headline) = '' AND a.inserted_at >= ?
                """, Rates.ts(since));
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    private static Long round(double value, boolean wasNull) {
        if (wasNull || !Double.isFinite(value)) {
            return null;
        }
        return Math.round(value);
    }

    private static String reason(String status, List<ManagementProcessDto> processes) {
        if ("UNKNOWN".equals(status)) {
            return "A required health check did not complete.";
        }
        if ("OPERATIONAL".equals(status)) {
            boolean waiting = processes.stream().anyMatch(process -> "WAITING_FOR_DATA".equals(process.status()));
            return waiting
                    ? "Checks are current. Some steps are still waiting for work."
                    : "Required checks are current.";
        }
        List<String> failed = names(processes, "FAILED");
        List<String> delayed = names(processes, "DELAYED");
        List<String> paused = names(processes, "PAUSED");
        if (("MAJOR_OUTAGE".equals(status) || "PARTIAL_OUTAGE".equals(status)) && !failed.isEmpty()) {
            return phrase(failed, "has failed.", "have failed.");
        }
        if (!delayed.isEmpty()) {
            return phrase(delayed, "is delayed.", "are delayed.");
        }
        if (!paused.isEmpty()) {
            return phrase(paused, "is paused.", "are paused.");
        }
        if (!failed.isEmpty()) {
            return phrase(failed, "has failed.", "have failed.");
        }
        return "Something needs attention.";
    }

    private static List<String> names(List<ManagementProcessDto> processes, String status) {
        List<String> names = new ArrayList<>();
        for (ManagementProcessDto process : processes) {
            if (status.equals(process.status())) {
                names.add(label(process.code()));
            }
        }
        return names;
    }

    private static String phrase(List<String> names, String one, String many) {
        return join(names) + " " + (names.size() == 1 ? one : many);
    }

    private static String join(List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() == 2) {
            return names.get(0) + " and " + names.get(1);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + ", and " + names.get(names.size() - 1);
    }

    static String label(String code) {
        return switch (code) {
            case "COLLECTION" -> "Article collection";
            case "PROCESSING" -> "Article processing";
            case "EMBEDDING" -> "Embedding generation";
            case "GROUPING" -> "Article grouping";
            case "COVERAGE" -> "Political coverage calculations";
            case "PUBLISHING" -> "Publishing";
            case "LIVE_UPDATES" -> "Real-time updates";
            case "DATABASE" -> "Database connectivity";
            default -> "A service";
        };
    }

    private static String uptimeText(Duration uptime) {
        long minutes = Math.max(0, uptime.toMinutes());
        if (minutes < 1) {
            return "Less than a minute";
        }
        if (minutes < 60) {
            return minutes == 1 ? "1 minute" : minutes + " minutes";
        }
        long hours = uptime.toHours();
        if (hours < 48) {
            return hours == 1 ? "1 hour" : hours + " hours";
        }
        long days = uptime.toDays();
        return days == 1 ? "1 day" : days + " days";
    }

    private static String bytes(long value) {
        if (value < 0) {
            return "Not recorded";
        }
        double megabytes = value / 1_048_576d;
        if (megabytes < 1024) {
            return String.format(Locale.US, "%.0f MB", megabytes);
        }
        return String.format(Locale.US, "%.1f GB", megabytes / 1024d);
    }

    private static String cpuText() {
        java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
            double load = sun.getProcessCpuLoad();
            if (Double.isFinite(load) && load >= 0d && load <= 1d) {
                return Math.round(load * 100d) + "% of this process";
            }
        }
        return null;
    }
}
