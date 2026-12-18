package com.newsrater.dto;

/**
 * One side of a review item. kind is ARTICLE, STORY, or SOURCE. lean is the counted lean of the
 * article or source, or null when unrated. articleCount is set for a story.
 */
public record ManagementReviewSideDto(
        String kind,
        Long articleId,
        String storyRef,
        String headline,
        String sourceName,
        String publishedAt,
        String lean,
        String url,
        Integer articleCount
) {
}
