package com.newsrater.dto;

/**
 * One story in the Stories list. ref is "s<storyId>" for a story readers can open or once could,
 * and "e<eventId>" for a grouped event that is not on the website. coverage is the public bar for
 * the published articles. waitingCount is articles held for review on this story.
 */
public record ManagementStoryRowDto(
        String ref,
        Long storyId,
        Long eventId,
        String headline,
        String origin,
        String status,
        int articleCount,
        int sourceCount,
        int waitingCount,
        BiasDistributionDto coverage,
        String createdAt,
        String updatedAt,
        boolean possibleMistake,
        Double leftShare,
        Double centerShare,
        Double rightShare
) {
}
