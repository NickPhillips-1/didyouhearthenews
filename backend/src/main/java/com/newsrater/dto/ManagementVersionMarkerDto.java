package com.newsrater.dto;

/**
 * A deployment marker for charts: when an algorithm version first started.
 */
public record ManagementVersionMarkerDto(
        String versionId,
        String at
) {
}
