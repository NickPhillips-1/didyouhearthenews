package com.newsrater.dto;

import java.time.Instant;

/**
 * One clip on the Watch shelf. This is not a story and has no outlet lean.
 * {@code embedUrl} is the player. {@code watchUrl} opens the same video on YouTube.
 * {@code imageUrl} and {@code publishedAt} may be null.
 */
public record WatchClipDto(
        String videoId,
        String seriesCode,
        String seriesName,
        String title,
        String watchUrl,
        String embedUrl,
        String imageUrl,
        Instant publishedAt
) {
}
