package com.newsrater.dto;

/**
 * The stored algorithm decision for one article, for technical details. Scores are null when they
 * were not recorded. similarity is the hashing-v1 cosine and is not the cutoff. actionScore is the
 * lemma score. evidenceSource is TRACE (cluster.fact_trace), MEMBERSHIP (scores still on the
 * membership row), or FEATURES (only stored token sets).
 */
public record ManagementDecisionDto(
        Long articleId,
        String headline,
        String decision,
        String decidedAt,
        boolean automatic,
        Long chosenEventId,
        String veto,
        Double objectScore,
        Double similarity,
        Double entityScore,
        Double timeScore,
        Double actionScore,
        Double placeScore,
        Integer contentOverlap,
        boolean identical,
        Long elapsedMs,
        int candidates,
        String algorithmVersion,
        String evidenceSource
) {
}
