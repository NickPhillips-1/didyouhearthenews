package com.newsrater.dto;

/**
 * Outstanding items per category. total is the sidebar badge.
 */
public record ManagementReviewCountsDto(
        long total,
        long mayBelongTogether,
        long mayBeWrong,
        long possibleDuplicates,
        long waitingForApproval,
        long needsRating
) {
}
