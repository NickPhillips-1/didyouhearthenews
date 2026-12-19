package com.newsrater.dto;

/**
 * Outstanding items per category. total is the sidebar badge. highPriority counts items whose
 * documented priority is HIGH. reviewedToday and correctionsToday count stored rows since local
 * midnight: a review verdict, and a grouping correction. A reversed row is left out of both.
 */
public record ManagementReviewCountsDto(
        long total,
        long mayBelongTogether,
        long mayBeWrong,
        long possibleDuplicates,
        long waitingForApproval,
        long needsRating,
        long highPriority,
        long reviewedToday,
        long correctionsToday
) {
}
