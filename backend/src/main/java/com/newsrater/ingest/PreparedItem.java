package com.newsrater.ingest;

import java.time.Instant;

/** One item from a fetched document, already parsed. */
public record PreparedItem(
        String dedupKey,
        String canonicalUrl,
        String headline,
        String excerpt,
        String imageUrl,
        String byline,
        String body,
        Instant publishedAt,
        Instant contentUpdatedAt,
        String rejectCode
) {
    public boolean rejected() {
        return rejectCode != null;
    }

    public PreparedItem reject(String code) {
        return new PreparedItem(
                dedupKey, canonicalUrl, headline, excerpt, imageUrl, byline, body,
                publishedAt, contentUpdatedAt, code);
    }

    public PreparedItem withDedup(String key) {
        return new PreparedItem(
                key, canonicalUrl, headline, excerpt, imageUrl, byline, body,
                publishedAt, contentUpdatedAt, rejectCode);
    }
}
