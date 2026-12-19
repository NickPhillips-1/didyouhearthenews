package com.newsrater.dto;

/**
 * One operational incident. id and recorded are null and false when monitoring has not stored it yet.
 * status is INVESTIGATING, IDENTIFIED, MONITORING, or RESOLVED. Acknowledging does not resolve it.
 */
public record ManagementIncidentDto(
        Long id,
        String service,
        String severity,
        String status,
        String startedAt,
        String lastSeenAt,
        String resolvedAt,
        Long affectedJobs,
        String summary,
        boolean recorded
) {
}
