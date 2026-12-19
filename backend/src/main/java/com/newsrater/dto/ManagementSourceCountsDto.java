package com.newsrater.dto;

/**
 * Counts for the News sources filters. issues is failing or delayed. topSharePct is the busiest
 * publication's share of collected articles, null when nothing has been collected. sourcesForHalf
 * is how many publications, largest first, account for half of collected articles.
 */
public record ManagementSourceCountsDto(
        long all,
        long approved,
        long waiting,
        long disabled,
        long unrated,
        long possibleDuplicates,
        long collecting,
        long issues,
        long paused,
        long rejected,
        Integer topSharePct,
        String topSourceName,
        Integer sourcesForHalf
) {
}
