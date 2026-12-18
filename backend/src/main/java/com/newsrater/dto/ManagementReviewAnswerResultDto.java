package com.newsrater.dto;

/**
 * Outcome of a review answer. outcome is APPLIED (the website changed), RECORDED (only the verdict was
 * stored), BLOCKED_READ_ONLY, or ALREADY_RESOLVED. changeId is set when a change was recorded.
 */
public record ManagementReviewAnswerResultDto(
        String itemId,
        String answer,
        String outcome,
        Long changeId,
        ManagementReviewCountsDto counts
) {
}
