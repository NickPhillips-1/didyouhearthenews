package com.newsrater.dto;

/**
 * A headline returned by a collection test. Nothing here is stored.
 */
public record ManagementSourceArticlePreviewDto(
        String headline,
        String url,
        String publishedAt
) {
}
