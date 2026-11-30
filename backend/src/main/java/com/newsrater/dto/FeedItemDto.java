package com.newsrater.dto;

import java.time.Instant;

/**
 * One recent article on the home feed. {@code publishedAt} may be null.
 * {@code imageUrl} is the briefing photo for that URL, or null when the
 * opened story has no real picture.
 */
public record FeedItemDto(
        String publisherName,
        String headline,
        Instant publishedAt,
        String url,
        String imageUrl
) {
}
