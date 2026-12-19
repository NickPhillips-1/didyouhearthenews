package com.newsrater.dto;

/**
 * One recorded job. attempts and traceId are null when this pipeline does not store them.
 * error is a short code for the disclosure, not a payload.
 */
public record ManagementJobDto(
        String id,
        String status,
        String startedAt,
        String finishedAt,
        Long durationMs,
        Integer attempts,
        String error,
        String traceId
) {
}
