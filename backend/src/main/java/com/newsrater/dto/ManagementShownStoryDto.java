package com.newsrater.dto;

/** A briefing a reader can open. The management page does not fetch the article. */
public record ManagementShownStoryDto(
        long storyId,
        String title,
        long articleCount,
        String createdAt
) {
}
