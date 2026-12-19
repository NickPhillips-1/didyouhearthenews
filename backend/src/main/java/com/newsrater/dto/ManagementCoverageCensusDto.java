package com.newsrater.dto;

/**
 * Totals for the stories in scope. completeness is rated articles / articles as a precise percent,
 * null when there are no articles. method is the calculation version, precise-v1.
 */
public record ManagementCoverageCensusDto(
        int stories,
        int articles,
        int sources,
        int ratedArticles,
        int unratedArticles,
        int ratedSources,
        int unratedSources,
        Double completeness,
        String method
) {
}
