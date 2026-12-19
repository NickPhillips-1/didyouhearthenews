package com.newsrater.dto;

/**
 * One feed of a news source. endpoint is technical detail. pollIntervalSeconds is null when the
 * feed uses the platform poll. paused is an administrator pause and does not delete articles.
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
        long articles,
        Integer pollIntervalSeconds,
        boolean paused
) {
}
