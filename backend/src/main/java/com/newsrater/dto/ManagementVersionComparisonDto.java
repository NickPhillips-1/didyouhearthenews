package com.newsrater.dto;

import java.util.List;

/**
 * Two versions on the same benchmark pairs. sharedPairs are labeled pairs both versions decided.
 * examples are pairs where the two versions disagree.
 */
public record ManagementVersionComparisonDto(
        ManagementVersionDto first,
        ManagementVersionDto second,
        long sharedPairs,
        long agreements,
        long disagreements,
        ManagementEstimateDto firstPrecision,
        ManagementEstimateDto secondPrecision,
        ManagementEstimateDto firstRecall,
        ManagementEstimateDto secondRecall,
        List<ManagementEvaluationPairDto> examples
) {
}
