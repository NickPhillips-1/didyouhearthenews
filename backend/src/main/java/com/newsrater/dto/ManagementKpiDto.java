package com.newsrater.dto;

public record ManagementKpiDto(
        long articlesIngested,
        long articlesToday,
        long activeClusters,
        long awaitingClustering,
        long clusteredArticles,
        long unclusteredArticles,
        long verifiedPublications,
        long untrackedPublications,
        long storiesWithBias,
        long pendingReviews,
        long processingFailures,
        Long averageProcessingMs,
        String lastIngestion,
        String lastClustering,
        String lastBias,
        boolean clusterEnabled,
        String asOf
) {
}
