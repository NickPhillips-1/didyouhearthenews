package com.newsrater.dto;

/**
 * A rate with its sample. ratio is numerator / denominator in [0, 1].
 * ratio is null when denominator is 0. Never NaN.
 */
public record ManagementRateDto(
        long numerator,
        long denominator,
        Double ratio
) {
}
