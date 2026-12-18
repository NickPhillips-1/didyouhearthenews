package com.newsrater.dto;

import java.util.List;

public record ManagementSeriesDto(
        String accuracy,
        String clusteringPrecision,
        String clusteringRecall,
        String f1Score,
        Double averageSimilarity,
        String incorrectGrouping,
        String missedGrouping,
        Double duplicateDetectionRate,
        Double manualCorrectionRate,
        Long averageProcessingMs,
        String calculationCorrectness,
        String sourceMatchingAccuracy,
        Double verifiedSourceCoverage,
        Double unknownSourceRate,
        String distributionDiscrepancies,
        String recalculationLatency,
        long staleDistributions,
        long manualClassificationCorrections,
        Long queueDepth,
        long failedJobs,
        long successfulJobs,
        Long retryCount,
        Long databaseQueryMs,
        Long eventSyncLatencyMs,
        List<ManagementSeriesPointDto> runs,
        List<ManagementSeriesPointDto> failures
) {
}
