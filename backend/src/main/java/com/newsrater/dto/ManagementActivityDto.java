package com.newsrater.dto;

public record ManagementActivityDto(
        long auditKey,
        String action,
        String headline,
        String occurredAt,
        Long eventId,
        Long articleId,
        String actor
) {
}
