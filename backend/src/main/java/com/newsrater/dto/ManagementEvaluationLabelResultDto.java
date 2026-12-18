package com.newsrater.dto;

/**
 * A stored answer, with the algorithm decision revealed. remaining counts unanswered pairs today.
 */
public record ManagementEvaluationLabelResultDto(
        long pairId,
        String answer,
        Boolean predictedSame,
        Double similarity,
        int remaining
) {
}
