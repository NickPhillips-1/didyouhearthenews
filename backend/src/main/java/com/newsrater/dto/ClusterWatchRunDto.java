package com.newsrater.dto;

import java.time.Instant;

/** One clustering pass. */
public record ClusterWatchRunDto(
        Instant startedAt,
        int seen,
        int cacheHits,
        int scored,
        int assigned,
        int created,
        int reviewed,
        long elapsedMs
) {
}
