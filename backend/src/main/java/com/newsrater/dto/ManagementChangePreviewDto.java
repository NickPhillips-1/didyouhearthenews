package com.newsrater.dto;

/**
 * What a change would do. allowed is false with blockedReason set when the server would refuse it.
 * visibleToReaders is true when the public website would look different. otherStory is the source of
 * a move, the absorbed story of a combine, or the new story of a separate, and null otherwise.
 */
public record ManagementChangePreviewDto(
        String kind,
        boolean allowed,
        String blockedReason,
        boolean visibleToReaders,
        ManagementStoryImpactDto story,
        ManagementStoryImpactDto otherStory
) {
}
