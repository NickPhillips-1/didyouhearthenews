package com.newsrater.dto;

import java.util.List;

/** One headline waiting in the cluster review queue. */
public record ClusterReviewDto(
        long membershipId,
        long eventId,
        Long storyId,
        String headline,
        String candidateTitle,
        String objectTokens,
        String veto,
        double objectScore,
        double cosine,
        double entityScore,
        double timeScore,
        double lemmaScore,
        double placeScore,
        List<String> sharedEntities
) {
}
