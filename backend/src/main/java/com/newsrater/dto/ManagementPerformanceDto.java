package com.newsrater.dto;

import java.util.List;

/**
 * The Algorithm performance page for one range. bucket is HOUR for 24 hours and DAY otherwise.
 * historyStartsAt is the first genuine data point, or null when there is none.
 */
public record ManagementPerformanceDto(
        String from,
        String to,
        String bucket,
        String baselineFrom,
        String baselineTo,
        String status,
        String historyStartsAt,
        List<ManagementMetricDto> incoming,
        List<ManagementMetricDto> grouping,
        ManagementAccuracyDto accuracy,
        List<ManagementAlertDto> alerts,
        List<ManagementVersionMarkerDto> markers,
        String algorithmVersion,
        ManagementBaselineDto baseline,
        ManagementTargetsDto targets,
        List<ManagementSizeBinDto> sizeBins,
        List<ManagementMetricDto> accuracyMetrics
) {
}
