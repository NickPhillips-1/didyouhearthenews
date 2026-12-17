package com.newsrater.dto;

import java.time.Instant;

/**
 * One recent article on the home feed. {@code publishedAt} may be null.
 * {@code imageUrl} is the briefing photo for that URL, or the feed photo
 * when the opened story has none. Null when neither is a real picture.
 * {@code distribution} is that one outlet: a full side when the catalog or
 * a proposal has a lean, otherwise one untracked article.
 * {@code storyId} is the published clustered briefing when this headline is an
 * approved member of that event. Otherwise it is the briefing whose title is
 * this headline and whose articles include this URL. Null when neither exists.
 * {@code awaitingReview} is true when the headline is still on the review
 * queue. That row has no {@code storyId} and does not open a briefing.
 */
public record FeedItemDto(
        String publisherName,
        String headline,
        Instant publishedAt,
        String url,
        String imageUrl,
        BiasDistributionDto distribution,
        Long storyId,
        boolean awaitingReview
) {
}
