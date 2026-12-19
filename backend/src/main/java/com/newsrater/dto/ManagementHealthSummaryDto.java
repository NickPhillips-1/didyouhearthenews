package com.newsrater.dto;

/**
 * The banner on System health. status is OPERATIONAL, DEGRADED, PARTIAL_OUTAGE, MAJOR_OUTAGE, or
 * UNKNOWN. failedJobs and pendingJobs are null when no step records that count. lastCheckAt is the
 * time of this check when the database answered, and null when that check failed.
 */
public record ManagementHealthSummaryDto(
        String status,
        String reason,
        int healthy,
        int degraded,
        int failed,
        int unknown,
        int paused,
        Long failedJobs,
        Long pendingJobs,
        String lastCheckAt,
        boolean checksFresh
) {
}
