package com.newsrater.dto;

import java.util.List;

public record ManagementActionRequest(
        String action,
        String reason,
        Long membershipId,
        Long eventId,
        Long destinationEventId,
        Long absorbedEventId,
        List<Long> articleKeys,
        String domain,
        String bias,
        Long storyId
) {
}
