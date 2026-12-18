package com.newsrater.dto;

import java.util.List;

/**
 * Overview section D. precision, recall, and f1 come from the rolling evaluation set only.
 * metrics holds single_article_share, average_story_size, and stories_corrected with the previous
 * period as baseline. status is the overall monitoring status.
 */
public record ManagementGroupingSummaryDto(
        String status,
        long completedReviews,
        ManagementEstimateDto precision,
        ManagementEstimateDto recall,
        ManagementEstimateDto f1,
        List<ManagementMetricDto> metrics,
        String periodFrom,
        String periodTo,
        String baselineFrom,
        String baselineTo
) {
}
