package com.newsrater.dto;

import java.util.List;

/**
 * How one story changed, from stored rows only. available is false when this metric was never
 * recorded; unavailable is then NO_HISTORY, NO_CONFIDENCE, or NONE_IN_RANGE. series is a running
 * count for articles and news sources. left, center, and right are the stored political-coverage
 * percents as ratios (percent / 100) and are empty for the other metrics. A missing point is
 * omitted, never filled with zero. Grouping confidence is never invented: the engine does not
 * store one, so that metric is always unavailable with NO_CONFIDENCE.
 */
public record ManagementStoryDevelopmentDto(
        String metric,
        String range,
        boolean available,
        String unavailable,
        String unit,
        List<ManagementPointDto> series,
        List<ManagementPointDto> left,
        List<ManagementPointDto> center,
        List<ManagementPointDto> right
) {
}
