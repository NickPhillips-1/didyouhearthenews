package com.newsrater.management;

import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementActivityPageDto;
import com.newsrater.dto.ManagementArticleDto;
import com.newsrater.dto.ManagementBiasDto;
import com.newsrater.dto.ManagementBriefDto;
import com.newsrater.dto.ManagementClusterDetailDto;
import com.newsrater.dto.ManagementClusterDto;
import com.newsrater.dto.ManagementClusteringDto;
import com.newsrater.dto.ManagementKpiDto;
import com.newsrater.dto.ManagementLeanSliceDto;
import com.newsrater.dto.ManagementOverviewDto;
import com.newsrater.dto.ManagementQueueDto;
import com.newsrater.dto.ManagementQueueItemDto;
import com.newsrater.dto.ManagementSeriesDto;
import com.newsrater.dto.ManagementSourceDto;
import com.newsrater.dto.ManagementStageDto;
import com.newsrater.service.AdminGate;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Assembles the management read models from stored rows. It does not run clustering. */
@Service
public class ManagementService {

    private static final String INSUFFICIENT = "Insufficient evaluation data";

    private static final String[] LEAN_IDS = {
            "LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT", "UNTRACKED"
    };

    private static final String[] LEAN_LABELS = {
            "Left", "Middle left", "Center", "Middle right", "Right", "Untracked"
    };

    private static final int PAGE = 50;

    private final ManagementStore store;

    private final FeatureFlags flags;

    private final AdminGate gate;

    private final boolean schedulingEnabled;

    private final long pollDelayMs;

    public ManagementService(
            ManagementStore store,
            FeatureFlags flags,
            AdminGate gate,
            @Value("${spring.task.scheduling.enabled:true}") boolean schedulingEnabled,
            @Value("${news-rater.ingest.poll-delay:60000}") long pollDelayMs) {
        this.store = store;
        this.flags = flags;
        this.gate = gate;
        this.schedulingEnabled = schedulingEnabled;
        this.pollDelayMs = pollDelayMs;
    }

    public ManagementOverviewDto overview() {
        Instant now = Instant.now();
        Instant today = now.truncatedTo(java.time.temporal.ChronoUnit.DAYS);
        long ingested = store.count("SELECT COUNT(*) FROM ingest.fact_article");
        long todayCount = store.count(
                "SELECT COUNT(*) FROM ingest.fact_article WHERE updated_at >= ?",
                java.sql.Timestamp.from(today));
        long active = store.count("SELECT COUNT(*) FROM cluster.dim_event");
        long awaiting = store.count("""
                SELECT COUNT(*) FROM ingest.fact_article f
                WHERE NOT EXISTS (
                    SELECT 1 FROM cluster.fact_membership m WHERE m.article_key = f.article_key)
                AND NOT EXISTS (
                    SELECT 1 FROM PUBLIC.fact_article p
                    JOIN ingest.dim_article a ON a.article_key = f.article_key
                    WHERE p.url = a.canonical_url)
                """);
        long clustered = store.count(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'APPROVED' AND event_key IS NOT NULL");
        long unclustered = awaiting + store.count(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE state IN ('UNPUBLISHABLE', 'REJECTED')");
        long verified = store.count(
                "SELECT COUNT(*) FROM ingest.dim_source WHERE is_current = TRUE AND approved = TRUE");
        long sources = store.count("SELECT COUNT(*) FROM ingest.dim_source WHERE is_current = TRUE");
        long untracked = store.count("""
                SELECT COUNT(DISTINCT d.domain) FROM ingest.dim_publisher_domain d
                WHERE NOT EXISTS (
                    SELECT 1 FROM PUBLIC.dim_outlet o WHERE LOWER(o.domain) = LOWER(d.domain))
                """);
        long withBias = store.count("""
                SELECT COUNT(DISTINCT story_key) FROM cluster.fact_distribution
                WHERE tracked_total > 0 AND story_key IS NOT NULL
                """);
        long pending = store.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'PENDING'");
        long rejected = store.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'REJECTED'");
        long unpublishable = store.count(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'UNPUBLISHABLE'");
        long failures = store.count("SELECT COUNT(*) FROM ingest.fact_ingestion_run WHERE status = 'FAILED'");
        Long average = store.averageRunMs();
        String lastIngest = store.maxTimestamp("""
                SELECT MAX(finished_at) FROM ingest.fact_ingestion_run WHERE status = 'SUCCEEDED'
                """);
        Instant lastRun = store.latestRun();
        String lastCluster = lastRun == null ? null : lastRun.toString();
        String lastBias = store.maxTimestamp("SELECT MAX(occurred_at) FROM cluster.fact_distribution");
        Duration uptime = Duration.ofMillis(Math.max(0L, now.toEpochMilli()
                - ManagementFactory.getRuntimeMXBean().getStartTime()));
        String runState = runState(
                flags.isCluster(), schedulingEnabled, lastRun, now, Duration.ofMillis(pollDelayMs), uptime);
        String pipeline = pipelineLabel(runState);
        ManagementKpiDto kpis = new ManagementKpiDto(
                ingested, todayCount, active, awaiting, clustered, unclustered, verified, untracked,
                withBias, pending, failures, average, lastIngest, lastCluster, lastBias,
                flags.isCluster(), now.toString());
        List<ManagementStageDto> stages = List.of(
                stage("ingest", "Article ingestion", lastIngest == null ? "Idle" : "Recorded",
                        ingested, null, null, failures == 0 ? 0d : null, null, lastIngest,
                        "Headlines stored by ingest. This page does not fetch pages."),
                stage("features", "Features and hash cache", "Part of clustering",
                        null, null, null, null, null, lastCluster,
                        "A cached local hash. Opening this page does not embed again."),
                stage("decide", "Story clustering", pipeline,
                        clustered, awaiting, null, null, average, lastCluster,
                        "The existing decider. Cosine is recorded and is not the cutoff."),
                stage("review", "Pending review", pending == 0 ? "Clear" : "Holding",
                        pending, pending, null, null, null, null,
                        "A hold is a veto or a weak object match. It is not a second model."),
                stage("publish", "Publication", "When the source is approved",
                        store.count("SELECT COUNT(*) FROM cluster.dim_event WHERE story_key IS NOT NULL"),
                        pending, null, null, null, lastCluster,
                        "Unapproved sources stay clustered and off the public story."),
                stage("bias", "Bias distribution", pipeline,
                        withBias, null, null, null, null, lastBias,
                        "Calculated when clustering publishes a story, from stored outlet leans. "
                                + "Same pass as clustering. Not a classification job."));
        ManagementBriefDto brief = new ManagementBriefDto(
                store.count("SELECT COUNT(*) FROM PUBLIC.fact_article"),
                store.storiesShown(),
                ingested,
                leanSlices(store.articleLeanCounts()),
                store.shownStories(12),
                new ManagementClusteringDto(
                        flags.isCluster(), clustered, awaiting, pending, rejected, unpublishable, failures,
                        INSUFFICIENT, runState));
        return new ManagementOverviewDto(kpis, brief, stages, gate.access().writesEnabled());
    }

    /**
     * Whether the clustering pass is alive. Bias distribution is written inside that
     * pass, so it uses the same state. {@code off} is the flag. {@code running} is a
     * pass inside three poll intervals. {@code starting} covers the wait before the
     * first poll. {@code down} is the flag on with scheduling off, or a pass that
     * has gone quiet.
     */
    static String runState(
            boolean enabled,
            boolean schedulingEnabled,
            Instant lastRun,
            Instant now,
            Duration pollDelay,
            Duration uptime) {
        if (!enabled) {
            return "off";
        }
        if (!schedulingEnabled) {
            return "down";
        }
        Duration delay = pollDelay == null || pollDelay.isZero() || pollDelay.isNegative()
                ? Duration.ofMinutes(1)
                : pollDelay;
        Duration fresh = delay.multipliedBy(3);
        if (lastRun != null && !lastRun.isAfter(now.plus(delay))
                && Duration.between(lastRun, now).compareTo(fresh) <= 0) {
            return "running";
        }
        Duration alive = uptime == null || uptime.isNegative() ? Duration.ZERO : uptime;
        if (alive.compareTo(delay.multipliedBy(2)) < 0) {
            return "starting";
        }
        return "down";
    }

    private static String pipelineLabel(String runState) {
        return switch (runState) {
            case "running" -> "Running";
            case "starting" -> "Starting";
            case "down" -> "Not running";
            default -> "Off";
        };
    }

    /**
     * Five catalog positions, then untracked. Percents use the largest remainder
     * over tracked articles only, so a slice with no articles stays at 0 and the
     * five percents sum to 100 when any article is tracked. Untracked {@code pct}
     * is null.
     */
    static List<ManagementLeanSliceDto> leanSlices(Map<String, Long> counts) {
        long[] n = new long[LEAN_IDS.length];
        long tracked = 0;
        for (int i = 0; i < LEAN_IDS.length; i++) {
            n[i] = counts == null ? 0L : counts.getOrDefault(LEAN_IDS[i], 0L);
            if (i < 5) {
                tracked += n[i];
            }
        }
        int[] pct = new int[5];
        if (tracked > 0) {
            double[] remainder = new double[5];
            int used = 0;
            for (int i = 0; i < 5; i++) {
                double exact = n[i] * 100.0 / tracked;
                pct[i] = (int) Math.floor(exact);
                remainder[i] = exact - pct[i];
                used += pct[i];
            }
            int left = 100 - used;
            while (left > 0) {
                int best = -1;
                for (int i = 0; i < 5; i++) {
                    if (n[i] == 0) {
                        continue;
                    }
                    if (best < 0 || remainder[i] > remainder[best]) {
                        best = i;
                    }
                }
                if (best < 0) {
                    break;
                }
                pct[best]++;
                remainder[best] = -1;
                left--;
            }
        }
        List<ManagementLeanSliceDto> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            rows.add(new ManagementLeanSliceDto(LEAN_IDS[i], LEAN_LABELS[i], n[i], pct[i]));
        }
        rows.add(new ManagementLeanSliceDto(LEAN_IDS[5], LEAN_LABELS[5], n[5], null));
        return rows;
    }

    public List<ManagementClusterDto> clusters() {
        return store.clusters(PAGE);
    }

    public ManagementClusterDetailDto cluster(long eventId) {
        ManagementClusterDto cluster = store.cluster(eventId);
        if (cluster == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Cluster not found");
        }
        long key = store.latestDistributionKey(eventId);
        return new ManagementClusterDetailDto(cluster, store.members(eventId), store.previousSummary(eventId, key + 1));
    }

    public ManagementArticleDto article(long articleId) {
        ManagementArticleDto article = store.article(articleId);
        if (article == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found");
        }
        return article;
    }

    public List<ManagementBiasDto> bias() {
        return store.biasPage(PAGE);
    }

    public ManagementBiasDto bias(long eventId) {
        ManagementBiasDto row = store.bias(eventId);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No distribution snapshot yet");
        }
        return row;
    }

    public List<ManagementSourceDto> sources() {
        List<ManagementSourceDto> rows = new ArrayList<>();
        for (ManagementSourceDto source : store.sources()) {
            String domain = firstDomain(source.domains());
            rows.add(new ManagementSourceDto(
                    source.code(),
                    source.name(),
                    source.approved(),
                    source.enabled(),
                    source.domains(),
                    store.catalogBias(domain),
                    store.proposalBias(domain)));
        }
        return rows;
    }

    public ManagementQueueDto queue(String kind) {
        String filter = kind == null || kind.isBlank() ? "pending" : kind;
        List<ManagementQueueItemDto> items = switch (filter) {
            case "veto" -> store.pending("veto");
            case "duplicate" -> store.duplicates();
            case "unapproved" -> store.unapprovedSources();
            case "conflict" -> store.conflicts();
            case "failed" -> store.failedRuns();
            case "incorrect" -> List.of();
            default -> store.pending("pending");
        };
        String note = "incorrect".equals(filter) ? INSUFFICIENT : null;
        return new ManagementQueueDto(note, items);
    }

    public ManagementActivityPageDto activity(Long before, String action, String query) {
        String filter = action == null || action.isBlank() ? null : action.trim().toUpperCase();
        List<com.newsrater.dto.ManagementActivityDto> rows = store.activity(before, filter, query, PAGE + 1);
        Long next = null;
        if (rows.size() > PAGE) {
            rows = rows.subList(0, PAGE);
            next = rows.get(rows.size() - 1).auditKey();
        }
        return new ManagementActivityPageDto(rows, next);
    }

    public ManagementSeriesDto series(Instant from, Instant to) {
        if (to.isBefore(from) || Duration.between(from, to).toDays() > 90) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a range of 90 days or less.");
        }
        long started = System.nanoTime();
        long assigned = store.auditCountIn(from, to, "ASSIGN", "CREATE");
        long corrections = store.auditCountIn(from, to, "REJECT", "SPLIT", "REASSIGN");
        long dedupes = store.auditCount("DEDUPE", from, to);
        long automatic = assigned + dedupes;
        Double correctionRate = automatic == 0 ? null : corrections / (double) automatic;
        Double duplicateRate = (assigned + dedupes) == 0 ? null : dedupes / (double) (assigned + dedupes);
        long verified = store.count(
                "SELECT COUNT(*) FROM ingest.dim_source WHERE is_current = TRUE AND approved = TRUE");
        long sources = store.count("SELECT COUNT(*) FROM ingest.dim_source WHERE is_current = TRUE");
        long ingested = store.count("SELECT COUNT(*) FROM ingest.fact_article");
        long untrackedArticles = store.count("""
                SELECT COUNT(*) FROM PUBLIC.fact_article a
                LEFT JOIN PUBLIC.dim_outlet o ON o.outlet_key = a.outlet_key
                WHERE o.outlet_key IS NULL OR o.bias = 'UNTRACKED'
                """);
        long queryMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        return new ManagementSeriesDto(
                INSUFFICIENT,
                INSUFFICIENT,
                INSUFFICIENT,
                INSUFFICIENT,
                store.averageCosine(from, to),
                INSUFFICIENT,
                INSUFFICIENT,
                duplicateRate,
                correctionRate,
                store.averageRunMs(),
                INSUFFICIENT,
                INSUFFICIENT,
                sources == 0 ? null : verified / (double) sources,
                ingested == 0 ? null : untrackedArticles / (double) Math.max(ingested, 1),
                INSUFFICIENT,
                "Calculated when a story is published",
                store.count("""
                        SELECT COUNT(*) FROM cluster.dim_event e
                        WHERE e.story_key IS NOT NULL
                        AND e.member_version > COALESCE((
                            SELECT MAX(d.member_version) FROM cluster.fact_distribution d
                            WHERE d.event_key = e.event_key), -1)
                        """),
                store.count("""
                        SELECT COUNT(*) FROM cluster.fact_admin_action WHERE action = 'OUTLET_BIAS'
                        """),
                store.count("""
                        SELECT COUNT(*) FROM ingest.fact_article f
                        WHERE NOT EXISTS (
                            SELECT 1 FROM cluster.fact_membership m WHERE m.article_key = f.article_key)
                        """),
                store.count("""
                        SELECT COUNT(*) FROM ingest.fact_ingestion_run
                        WHERE status = 'FAILED' AND finished_at >= ? AND finished_at < ?
                        """, java.sql.Timestamp.from(from), java.sql.Timestamp.from(to)),
                store.count("""
                        SELECT COUNT(*) FROM cluster.fact_run WHERE started_at >= ? AND started_at < ?
                        """, java.sql.Timestamp.from(from), java.sql.Timestamp.from(to)),
                null,
                queryMs,
                null,
                store.runsSince(from, to),
                store.failuresSince(from, to));
    }

    private static ManagementStageDto stage(
            String id, String label, String status, Long volume, Long queue, Double success, Double failure,
            Long latency, String last, String note) {
        return new ManagementStageDto(id, label, status, volume, queue, success, failure, latency, last, note);
    }

    private static String firstDomain(String domains) {
        if (domains == null || domains.isBlank()) {
            return null;
        }
        int comma = domains.indexOf(',');
        return (comma < 0 ? domains : domains.substring(0, comma)).trim();
    }
}
