package com.newsrater.dto;

/**
 * An accuracy estimate from reviewed article pairs. numerator and denominator are the raw
 * reviewed counts in scope; "I'm not sure" answers are excluded from both. value is the
 * estimate in [0, 1] (stratum-weighted where docs/management.md says so) and is null unless
 * enoughData. low and high are a 95% Wilson interval on numerator / denominator, or null.
 * minimum is the configured number of reviews required before value is shown.
 */
public record ManagementEstimateDto(
        long numerator,
        long denominator,
        Double value,
        Double low,
        Double high,
        int minimum,
        boolean enoughData
) {
}
