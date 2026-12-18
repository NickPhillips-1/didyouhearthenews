package com.newsrater.dto;

/**
 * What is on the website and what was collected. Predicates are in docs/management.md.
 * Story counts are published stories unless the name says otherwise.
 */
public record ManagementSiteDto(
        long publishedStories,
        long publishedArticles,
        long hiddenStories,
        long unpublishedStories,
        long singleArticleStories,
        long multiArticleStories,
        long multiSourceStories,
        long articlesCollected,
        long articlesCollectedLast24h,
        long articlesGrouped,
        long articlesWaitingForReview,
        long articlesLeftOut,
        long newsSources,
        long approvedNewsSources,
        long activeNewsSources
) {
}
