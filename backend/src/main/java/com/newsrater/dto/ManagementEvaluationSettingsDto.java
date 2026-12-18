package com.newsrater.dto;

/**
 * Daily review settings. dailyPairs is between minimumDailyPairs and maximumDailyPairs. minimumReviews
 * is the sample needed before accuracy is shown. benchmarkFrozenAt is null until the benchmark is full.
 */
public record ManagementEvaluationSettingsDto(
        int dailyPairs,
        int minimumDailyPairs,
        int maximumDailyPairs,
        int minimumReviews,
        int benchmarkSize,
        long benchmarkPairs,
        String benchmarkFrozenAt
) {
}
