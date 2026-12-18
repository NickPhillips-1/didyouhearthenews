package com.newsrater.dto;

public record ManagementStageDto(
        String id,
        String label,
        String status,
        Long volume,
        Long queueSize,
        Double successRate,
        Double failureRate,
        Long latencyMs,
        String lastExecution,
        String note
) {
}
