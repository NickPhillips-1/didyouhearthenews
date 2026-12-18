package com.newsrater.dto;

/**
 * Body of a pair answer: SAME, DIFFERENT, or NOT_SURE.
 */
public record ManagementEvaluationLabelRequest(
        String answer
) {
}
