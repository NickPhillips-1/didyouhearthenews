package com.newsrater.watch;

import java.time.Instant;

/** One clip ready to store. {@code imageUrl} and {@code publishedAt} may be null. */
public record ParsedClip(
        String videoId,
        String seriesCode,
        String title,
        String watchUrl,
        String imageUrl,
        Instant publishedAt
) {
}
