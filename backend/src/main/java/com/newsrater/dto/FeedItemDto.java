package com.newsrater.dto;

import java.time.Instant;

/** One recent article on the home feed. {@code publishedAt} may be null. */
public record FeedItemDto(
        String publisherName,
        String headline,
        Instant publishedAt,
        String url
) {
}
