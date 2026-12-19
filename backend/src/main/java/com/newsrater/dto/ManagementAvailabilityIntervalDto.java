package com.newsrater.dto;

/**
 * One block of a service's recent history. status is HEALTHY, DEGRADED, FAILED, or UNKNOWN.
 * durationSeconds is monitored time and is null when the block was not monitored.
 */
public record ManagementAvailabilityIntervalDto(
        String start,
        String end,
        String status,
        String reason,
        Long durationSeconds
) {
}
