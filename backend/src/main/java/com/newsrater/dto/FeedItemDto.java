package com.newsrater.dto;

import java.time.Instant;

/**
 * One recent article on the home feed. {@code publishedAt} may be null.
 * {@code imageUrl} is the briefing photo for that URL, or the feed photo
 * when the opened story has none. Null when neither is a real picture.
 * {@code distribution} is that one outlet: a full side when the catalog or
 * a proposal has a lean, otherwise one untracked article.
 * {@code storyId} is the briefing whose title is this headline and whose
 * articles include this URL. Null when that briefing does not exist yet.
 */
public record FeedItemDto(
        String publisherName,
        String headline,
        Instant publishedAt,
        String url,
        String imageUrl,
        BiasDistributionDto distribution,
        Long storyId
) {
}
