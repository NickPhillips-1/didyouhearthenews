package com.newsrater.dto;

/**
 * Body of a review answer. answer is a ManagementReviewAnswer. note is optional.
 */
public record ManagementReviewAnswerRequest(
        String answer,
        String note
) {
}
