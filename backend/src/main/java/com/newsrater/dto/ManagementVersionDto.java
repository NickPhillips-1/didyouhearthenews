package com.newsrater.dto;

import java.util.List;

/**
 * One algorithm version. firstSeenAt is when a process first started with it (the deployment time
 * on this machine). backfilled is true when the row was reconstructed. benchmarkPrecision and
 * benchmarkRecall are null when this version never ran on the benchmark. changedFromPrevious lists the
 * threshold names that differ from the previous version.
 */
public record ManagementVersionDto(
        String versionId,
        String engineVersion,
        String embedderVersion,
        String configHash,
        List<ManagementThresholdDto> thresholds,
        String firstSeenAt,
        String lastSeenAt,
        boolean current,
        boolean backfilled,
        Long decisions,
        Long averageDecisionMs,
        Long averagePassMs,
        ManagementEstimateDto benchmarkPrecision,
        ManagementEstimateDto benchmarkRecall,
        List<String> changedFromPrevious
) {
}
