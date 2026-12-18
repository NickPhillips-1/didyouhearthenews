package com.newsrater.dto;

public record ManagementBiasDto(
        long eventId,
        Long storyId,
        String headline,
        int totalArticles,
        int uniquePublications,
        int leftCount,
        int leanLeftCount,
        int centerCount,
        int leanRightCount,
        int rightCount,
        int untrackedCount,
        BiasDistributionDto distribution,
        int ratingCoverage,
        String calculatedAt,
        String status,
        String reason,
        String previousSummary
) {
}
