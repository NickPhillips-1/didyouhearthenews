package com.newsrater.dto;

/** Underlying event counts for one window. These are stored records, not grouped timeline rows. */
public record ManagementActivitySummaryDto(
        String from,
        String to,
        long events,
        long storiesUpdated,
        long articlesAdded,
        long manualCorrections,
        long errors
) {
}
