package com.newsrater.dto;

import java.time.Instant;
import java.util.List;

/** One briefing row for the search panel. No coverage curve. */
public record StorySearchHitDto(
        Long id,
        String title,
        Instant createdAt,
        int articleCount,
        String imageUrl,
        String summary,
        List<String> outletNames
) {
}
