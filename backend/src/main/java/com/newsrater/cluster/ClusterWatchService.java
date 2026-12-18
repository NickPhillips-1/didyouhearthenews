package com.newsrater.cluster;

import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ClusterWatchDecisionDto;
import com.newsrater.dto.ClusterWatchDto;
import com.newsrater.dto.ClusterWatchRunDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Lag and assignment drift, recomputed on each call. Alert flags are remembered
 * only so the process logs the transition in and the clear line on the way out.
 * Drift counts grouping corrections from {@code cluster.fact_correction}; answering a held
 * article is a review, not a correction.
 */
@Service
public class ClusterWatchService {

    private static final Logger log = LoggerFactory.getLogger(ClusterWatchService.class);

    private final FeatureFlags flags;
    private final ClusterWatchSettings settings;
    private final ClusterStore store;
    private boolean lagOpen;
    private boolean driftOpen;

    public ClusterWatchService(FeatureFlags flags, ClusterWatchSettings settings, ClusterStore store) {
        this.flags = flags;
        this.settings = settings;
        this.store = store;
    }

    public synchronized ClusterWatchDto snapshot() {
        ClusterWatchDto dto = compute();
        if (dto.lagAlert() && !lagOpen) {
            log.warn("cluster.lag oldestMs={} unlabeled={}", dto.oldestLagMs(), dto.unlabeled());
        } else if (!dto.lagAlert() && lagOpen) {
            log.info("cluster.lag clear");
        }
        if (dto.driftAlert() && !driftOpen) {
            log.warn(
                    "cluster.drift rate={} corrections={} decisions={} reviewRate={}",
                    dto.correctionRate(), dto.corrections(), dto.decisions(), dto.reviewRate());
        } else if (!dto.driftAlert() && driftOpen) {
            log.info("cluster.drift clear");
        }
        lagOpen = dto.lagAlert();
        driftOpen = dto.driftAlert();
        return dto;
    }

    private ClusterWatchDto compute() {
        if (!flags.isCluster()) {
            return new ClusterWatchDto(false, false, false, 0, 0L, 0, 0, 0d, 0d, List.of(), List.of(), List.of());
        }
        Instant now = Instant.now();
        List<ClusterStore.Incoming> waiting = waiting();
        long oldestLagMs = oldestLagMs(waiting, now);
        boolean lagAlert = oldestLagMs > settings.getLagAlert().toMillis();
        Instant since = now.minus(settings.getDriftWindow());
        int corrections = store.correctionsSince(since);
        int decisions = store.automaticDecisionsSince(since);
        double correctionRate = decisions == 0 ? 0d : (double) corrections / decisions;
        boolean driftAlert = decisions >= settings.getDriftMinDecisions()
                && correctionRate > settings.getDriftRate();
        long[] reviewed = store.reviewTotals(since);
        double reviewRate = reviewed[1] == 0 ? 0d : (double) reviewed[0] / reviewed[1];
        List<ClusterWatchDecisionDto> recent = store.recentDecisions().stream()
                .map(row -> new ClusterWatchDecisionDto(
                        row.action(),
                        row.headline() == null ? "" : row.headline(),
                        row.occurredAt(),
                        row.veto(),
                        row.objectTokens() == null ? "" : row.objectTokens(),
                        row.candidateTitle(),
                        row.lemma(),
                        row.objectScore(),
                        row.cosine(),
                        row.entityScore(),
                        row.timeScore(),
                        row.lemmaScore(),
                        row.placeScore()))
                .toList();
        List<ClusterWatchRunDto> runs = store.recentRuns().stream().map(ClusterWatchService::runDto).toList();
        List<ClusterWatchRunDto> series = store.chartRuns(since).stream().map(ClusterWatchService::runDto).toList();
        return new ClusterWatchDto(
                true,
                lagAlert,
                driftAlert,
                waiting.size(),
                oldestLagMs,
                corrections,
                decisions,
                correctionRate,
                reviewRate,
                recent,
                runs,
                series);
    }

    /** Rows still due for grouping, the oldest wait, and whether it is past the lag alert. Zero while the flag is off. */
    public Lag lag() {
        if (!flags.isCluster()) {
            return new Lag(0, 0L, false);
        }
        List<ClusterStore.Incoming> waiting = waiting();
        long oldest = oldestLagMs(waiting, Instant.now());
        return new Lag(waiting.size(), oldest, oldest > settings.getLagAlert().toMillis());
    }

    public record Lag(int unlabeled, long oldestLagMs, boolean alert) {
    }

    private static ClusterWatchRunDto runDto(ClusterStore.WatchRun row) {
        return new ClusterWatchRunDto(
                row.startedAt(),
                row.seen(),
                row.cacheHits(),
                row.scored(),
                row.assigned(),
                row.created(),
                row.reviewed(),
                row.elapsedMs());
    }

    /**
     * Unlabeled rows the pipeline is still supposed to cluster. A pasted URL, a blank
     * headline, and a blank URL stay out, so a skip does not read as waiting.
     */
    private List<ClusterStore.Incoming> waiting() {
        Set<String> pasted = store.publicUrls();
        List<ClusterStore.Incoming> due = new ArrayList<>();
        for (ClusterStore.Incoming row : store.unlabeled()) {
            if (row.headline() == null || row.headline().isBlank() || row.url() == null || row.url().isBlank()) {
                continue;
            }
            if (pasted.contains(row.url())) {
                continue;
            }
            due.add(row);
        }
        return due;
    }

    private static long oldestLagMs(List<ClusterStore.Incoming> waiting, Instant now) {
        Instant oldest = null;
        for (ClusterStore.Incoming row : waiting) {
            Instant updated = row.updatedAt();
            if (updated == null) {
                continue;
            }
            if (oldest == null || updated.isBefore(oldest)) {
                oldest = updated;
            }
        }
        if (oldest == null) {
            return 0L;
        }
        Duration age = Duration.between(oldest, now);
        return age.isNegative() ? 0L : age.toMillis();
    }
}
