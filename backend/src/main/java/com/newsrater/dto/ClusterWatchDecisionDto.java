package com.newsrater.dto;

import java.time.Instant;

/** One recent cluster audit row, with the scores stored for that headline. */
public record ClusterWatchDecisionDto(
        String action,
        String headline,
        Instant occurredAt,
        String veto,
        String objectTokens,
        String candidateTitle,
        String lemma,
        double objectScore,
        double cosine,
        double entityScore,
        double timeScore,
        double lemmaScore,
        double placeScore
) {
}
