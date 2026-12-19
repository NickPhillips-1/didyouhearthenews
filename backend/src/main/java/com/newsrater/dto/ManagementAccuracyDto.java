package com.newsrater.dto;

import java.util.List;

/**
 * Verified grouping accuracy for one dataset (ROLLING or BENCHMARK). completedReviews counts
 * representative SAME and DIFFERENT answers in scope. notSureReviews, skippedReviews, and
 * targetedReviews are counted apart and never enter the estimates. storiesCorrected is distinct
 * reviewed stories that needed a grouping correction over distinct reviewed stories in the window. correctionActions counts every
 * correction action in the window.
 */
public record ManagementAccuracyDto(
        String dataset,
        long completedReviews,
        long notSureReviews,
        long skippedReviews,
        long targetedReviews,
        int minimumReviews,
        ManagementEstimateDto precision,
        ManagementEstimateDto recall,
        ManagementEstimateDto f1,
        ManagementEstimateDto incorrectMerges,
        ManagementEstimateDto incorrectSplits,
        ManagementRateDto storiesCorrected,
        long correctionActions,
        List<ManagementPointDto> precisionSeries,
        List<ManagementPointDto> recallSeries
) {
}
