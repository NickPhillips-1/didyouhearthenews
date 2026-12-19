package com.newsrater.dto;

import java.util.List;

/**
 * One Overview chart. current is the live total (or the latest measured value). previous is the
 * value at the start of the range. change is current minus previous. changePct is change / previous
 * when previous is not zero. series is oldest first; a null point is a gap, never a zero. left,
 * center, and right are set for political_coverage and empty otherwise. Percents are of rated
 * news sources, never of articles classified one by one.
 */
public record ManagementDashboardChartDto(
        String metric,
        String range,
        String bucket,
        String unit,
        String asOf,
        Double current,
        Double previous,
        Double change,
        Double changePct,
        String direction,
        List<ManagementPointDto> series,
        List<ManagementPointDto> left,
        List<ManagementPointDto> center,
        List<ManagementPointDto> right
) {
}
