package com.newsrater.dto;

/**
 * Fields for adding or editing a news source. lean is omitted to leave the source unrated.
 * evidenceUrl is required when lean names a side.
 */
public record ManagementSourceDraftRequest(
        String name,
        String website,
        String feedUrl,
        String lean,
        String evidenceUrl,
        String note,
        Integer pollIntervalSeconds
) {
}
