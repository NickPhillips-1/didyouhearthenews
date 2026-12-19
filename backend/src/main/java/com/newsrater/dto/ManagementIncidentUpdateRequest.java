package com.newsrater.dto;

/** Confirmation for an incident status change. confirm must be UPDATE. RESOLVED is rejected. */
public record ManagementIncidentUpdateRequest(
        String confirm,
        String status
) {
}
