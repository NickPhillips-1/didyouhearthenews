package com.newsrater.dto;

/**
 * Counts for every Stories filter, ignoring paging and the search text.
 */
public record ManagementStoryCountsDto(
        long all,
        long published,
        long hidden,
        long notPublished,
        long waitingForReview,
        long singleArticle,
        long multiArticle,
        long multiSource,
        long possibleMistakes,
        long recentlyUpdated
) {
}
