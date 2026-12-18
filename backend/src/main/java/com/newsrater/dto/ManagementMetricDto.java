package com.newsrater.dto;

import java.util.List;

/**
 * One monitored measurement with its comparison. available is false when the data does not exist
 * (unavailableReason says why); then every number is null and series is empty. current and baseline
 * are null when their window has no data. currentNumerator and baselineNumerator are set for ratio
 * and average units. currentSample and baselineSample count the items behind each value (for a ratio
 * this is the denominator). change is current minus baseline in the metric unit, or null. status is
 * a ManagementMonitorStatus. series is the chart for the selected range, oldest first.
 */
public record ManagementMetricDto(
        String code,
        String category,
        String unit,
        boolean available,
        String unavailableReason,
        Double current,
        Long currentNumerator,
        Long currentSample,
        Double baseline,
        Long baselineNumerator,
        Long baselineSample,
        Double change,
        String direction,
        String status,
        List<ManagementPointDto> series
) {
}
