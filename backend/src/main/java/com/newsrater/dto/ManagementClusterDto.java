package com.newsrater.dto;

public record ManagementClusterDto(
        long eventId,
        Long storyId,
        String headline,
        int articleCount,
        int publicationCount,
        String openedAt,
        String updatedAt,
        BiasDistributionDto distribution,
        int pendingMismatches
) {
}
