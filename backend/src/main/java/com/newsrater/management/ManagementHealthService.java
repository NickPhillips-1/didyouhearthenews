package com.newsrater.management;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterWatchService;
import com.newsrater.cluster.Embedder;
import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementHealthDto;
import com.newsrater.dto.ManagementProcessDto;
import com.newsrater.dto.ManagementProcessErrorDto;
import com.newsrater.ingest.IngestSettings;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * System health: one status per process, checked in the order Paused, Failed, Delayed, Running,
 * Waiting for data, Working normally. Counts cover the last 24 hours unless a process says otherwise.
 * Raw codes and keys go in {@code technical}; the page keeps them behind "View technical details".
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
            IngestSettings ingest,
            @Value("${news-rater.ingest.poll-delay:60000}") long pollDelayMs) {
        this.jdbc = jdbc;
        this.flags = flags;
        this.sources = sources;
        this.index = index;
        this.watch = watch;
        this.pipeline = pipeline;
        this.events = events;
        this.poll = Duration.ofMillis(pollDelayMs <= 0 ? 60000 : pollDelayMs);
        this.lease = ingest.getLeaseFor() == null ? Duration.ofMinutes(5) : ingest.getLeaseFor();
    }

    public ManagementHealthDto health() {
        Instant now = Instant.now();
        Instant dayAgo = now.minus(Duration.ofHours(24));
        Duration uptime = Duration.ofMillis(Math.max(0L, now.toEpochMilli()
                - ManagementFactory.getRuntimeMXBean().getStartTime()));
        List<ManagementProcessDto> processes = new ArrayList<>();
        processes.add(collection(now, dayAgo));
        ManagementProcessDto grouping = grouping(now, dayAgo, uptime);
        processes.add(processing(now, dayAgo, grouping));
        processes.add(embedding(dayAgo, grouping));
        processes.add(grouping);
        processes.add(coverage(now, dayAgo));
        processes.add(publishing(now, dayAgo));
        processes.add(live(now));
        processes.add(database());
        return new ManagementHealthDto(Rates.iso(now), processes);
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
        Long[] average = new Long[1];
        jdbc.query("""
                SELECT status, COUNT(*) AS n,
                       AVG(EXTRACT(EPOCH FROM finished_at) - EXTRACT(EPOCH FROM started_at)) AS seconds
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
                FROM ingest.fact_ingestion_run WHERE finished_at >= ?
                """, Double.class, Rates.ts(dayAgo));
        average[0] = seconds == null ? null : Math.round(seconds * 1000);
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
        boolean running = false;
        boolean anyRun = false;
        Instant lastSuccess = null;
        List<String> failing = new ArrayList<>();
        for (ManagementSourceService.Feed feed : collecting) {
            anyRun |= feed.lastStatus() != null;
            running |= feed.running();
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
        } else if (running) {
            status = "RUNNING";
        } else if (collecting.isEmpty() || !anyRun) {
            status = "WAITING_FOR_DATA";
        } else {
            status = "WORKING";
        }
        String technical = "collecting_feeds=" + collecting.size() + "; newest_run_failed=" + newestFailed
                + "; failing_twice=" + String.join(",", failing) + "; poll_delay=" + poll + "; lease=" + lease
                + "; request_timeout=PT10S";
        return new ManagementProcessDto("COLLECTION", status, Rates.iso(lastSuccess), counts[0], counts[1], null,
                average[0], errors, technical);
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
        return new ManagementProcessDto("GROUPING", status, Rates.iso(lastPass), (long) runs[0], failed,
                (long) lag.unlabeled(), average == null ? null : Math.round(average), errors, technical);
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
        String status = grouping.status();
        long seen = decided + failures;
        if (!"PAUSED".equals(status) && seen > 0 && failures / (double) seen > 0.01) {
            status = "FAILED";
        }
        return new ManagementProcessDto("PROCESSING", status, grouping.lastSuccessAt(), decided, failures,
                grouping.waiting(), decisionMs == null ? null : Math.round(decisionMs), List.of(),
                "unpublishable_or_blank=" + failures + "; decisions=" + decided + "; threshold=0.01");
    }

    private ManagementProcessDto embedding(Instant dayAgo, ManagementProcessDto processing) {
        long[] totals = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0) AS seen,
                       COALESCE(SUM(CAST(cache_hits AS BIGINT)), 0) AS hits
                FROM cluster.fact_run WHERE started_at >= ?
                """, (rs, row) -> new long[] {rs.getLong("seen"), rs.getLong("hits")}, Rates.ts(dayAgo));
        long blank = blankVectors(dayAgo);
        String status = "FAILED".equals(processing.status()) ? "FAILED" : processing.status();
        return new ManagementProcessDto("EMBEDDING", status, processing.lastSuccessAt(), totals[0], blank,
                processing.waiting(), null, List.of(),
                "embedder=" + Embedder.VERSION + "; cache_hits=" + totals[1] + "; runs_locally=true");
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
        return new ManagementProcessDto("COVERAGE", status, Rates.iso(last), written, 0L, null, null, List.of(),
                technical);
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
        long published = count("""
                SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'BRIEFING' AND occurred_at >= ?
                """, Rates.ts(dayAgo));
        Instant last = jdbc.query("SELECT MAX(occurred_at) AS last_at FROM cluster.fact_audit WHERE action = 'BRIEFING'",
                rs -> rs.next() ? Rates.instant(rs, "last_at") : null);
        long events = count("SELECT COUNT(*) FROM cluster.dim_event");
        String status = !flags.isCluster() ? "PAUSED" : held > 0 ? "DELAYED" : events == 0 ? "WAITING_FOR_DATA" : "WORKING";
        return new ManagementProcessDto("PUBLISHING", status, Rates.iso(last), published, 0L, held, null, List.of(),
                "groups_waiting_for_a_story=" + held);
    }

    private ManagementProcessDto live(Instant now) {
        ManagementEvents.Stats stats = events.stats();
        boolean recentFailure = stats.lastFailed() != null && stats.lastFailed().isAfter(now.minus(Duration.ofMinutes(5)));
        boolean noneSince = stats.lastSent() == null || stats.lastSent().isBefore(stats.lastFailed() == null
                ? Instant.EPOCH : stats.lastFailed());
        String status = recentFailure && noneSince && stats.connections() == 0 ? "FAILED"
                : stats.sent() == 0 ? "WAITING_FOR_DATA" : "WORKING";
        return new ManagementProcessDto("LIVE_UPDATES", status, Rates.iso(stats.lastSent()), stats.sent(), stats.failed(),
                null, null, List.of(), "open_connections=" + stats.connections() + "; counts_since_start=true");
    }

    private ManagementProcessDto database() {
        long started = System.nanoTime();
        String status;
        String technical;
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            long elapsed = (System.nanoTime() - started) / 1_000_000L;
            status = elapsed > 1000 ? "DELAYED" : "WORKING";
            technical = "select_1_ms=" + elapsed;
            return new ManagementProcessDto("DATABASE", status, Rates.iso(Instant.now()), null, null, null, elapsed,
                    List.of(), technical);
        } catch (RuntimeException ex) {
            return new ManagementProcessDto("DATABASE", "FAILED", null, null, null, null, null,
                    List.of(new ManagementProcessErrorDto(Rates.iso(Instant.now()), "database", JobRecorder.code(ex), null)),
                    "error=" + JobRecorder.code(ex));
        }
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
}
