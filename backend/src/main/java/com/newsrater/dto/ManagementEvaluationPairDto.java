package com.newsrater.dto;

/**
 * One article pair to check. predictedSame, similarity, and algorithmVersion are null until the pair
 * is answered, so the algorithm's decision does not steer the answer. representative is true only for
 * the random strata that feed accuracy.
 */
public record ManagementEvaluationPairDto(
        long pairId,
        ManagementReviewSideDto left,
        ManagementReviewSideDto right,
        String samplingMethod,
        boolean representative,
        String answer,
        String answeredAt,
        Boolean predictedSame,
        Double similarity,
        String algorithmVersion
) {
}
