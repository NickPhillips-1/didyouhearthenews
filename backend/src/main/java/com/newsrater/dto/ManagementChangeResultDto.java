package com.newsrater.dto;

/**
 * An applied change. storyRef and otherStoryRef are the refs after the change.
 */
public record ManagementChangeResultDto(
        long changeId,
        boolean reversible,
        String storyRef,
        String otherStoryRef
) {
}
