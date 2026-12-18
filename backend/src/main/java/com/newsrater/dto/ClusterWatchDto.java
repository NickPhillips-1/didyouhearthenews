package com.newsrater.dto;

import java.util.List;

/** Lag, assignment drift, recent runs, and the newest cluster decisions. */
public record ClusterWatchDto(
        boolean enabled,
        boolean lagAlert,
        boolean driftAlert,
        int unlabeled,
        long oldestLagMs,
        int corrections,
        int decisions,
        double correctionRate,
        double reviewRate,
        List<ClusterWatchDecisionDto> recent,
        List<ClusterWatchRunDto> runs,
        List<ClusterWatchRunDto> series
) {
}
