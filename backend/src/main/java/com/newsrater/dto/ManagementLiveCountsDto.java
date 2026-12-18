package com.newsrater.dto;

/**
 * Cheap counters for the sidebar badge and the live header. attention is the number of open attention items.
 */
public record ManagementLiveCountsDto(
        String asOf,
        long waitingForReview,
        long attention,
        long publishedStories,
        long publishedArticles,
        long articlesCollected,
        long openAlerts
) {
}
