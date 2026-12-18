package com.newsrater.dto;

/**
 * Operational clustering counts. {@code runState} is {@code off}, {@code running},
 * {@code starting}, or {@code down}. Bias distribution uses the same pass.
 * Accuracy stays a sentence until a labeled set exists.
 */
public record ManagementClusteringDto(
        boolean enabled,
        long joined,
        long waiting,
        long held,
        long rejected,
        long unpublishable,
        long ingestFailures,
        String accuracy,
        String runState
) {
}
