package com.newsrater.dto;

/**
 * One feed of a news source. endpoint is technical detail.
 */
public record ManagementFeedDto(
        String code,
        String kind,
        String endpoint,
        boolean approved,
        boolean enabled,
        String reviewedAt,
        String lastSuccessAt,
        String lastFailureAt,
        long articles
) {
}
