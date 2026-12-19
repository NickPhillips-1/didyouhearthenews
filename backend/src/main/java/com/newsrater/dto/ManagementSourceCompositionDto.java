package com.newsrater.dto;

import java.util.List;

/**
 * Political composition of news sources, not of articles. scope is ALL or APPROVED.
 * three folds Lean Left into Left and Lean Right into Right. five lists LEFT, LEAN_LEFT, CENTER,
 * LEAN_RIGHT, RIGHT. unrated is outside the percentage base. Percents are null on the five-way
 * split only when nothing is rated.
 */
public record ManagementSourceCompositionDto(
        String scope,
        long total,
        long rated,
        long unrated,
        BiasDistributionDto three,
        List<ManagementCoverageSliceDto> five
) {
}
