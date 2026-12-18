package com.newsrater.dto;

public record ManagementQueueItemDto(
        String kind,
        String title,
        String detail,
        Long membershipId,
        Long eventId,
        Long articleId,
        Long storyId,
        String domain
) {
}
