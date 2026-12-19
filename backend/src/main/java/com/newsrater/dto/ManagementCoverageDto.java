package com.newsrater.dto;

import java.util.List;

/**
 * Political coverage for one story or for the whole site. threeWay is exactly what
 * BiasDistributionService returns for the same articles, so it equals the public bar. threeWayBySource
 * uses the same rounding with one count per unique news source. Both keep the public shape: percents
 * are 0 when trackedTotal is 0, so the UI shows the no-ratings state instead of printing them.
 * fiveWay and fiveWayBySource list LEFT, LEAN_LEFT, CENTER, LEAN_RIGHT, RIGHT in that order.
 * state is NO_RATINGS, ONE_RATED_SOURCE, or COMPARABLE.
 * precise and preciseBySource are the same counts as precise percents. They do not hand a remainder
 * to one side. The integer percents on threeWay stay the public bar.
 */
public record ManagementCoverageDto(
        BiasDistributionDto threeWay,
        List<ManagementCoverageSliceDto> fiveWay,
        BiasDistributionDto threeWayBySource,
        List<ManagementCoverageSliceDto> fiveWayBySource,
        int articles,
        int ratedArticles,
        int unratedArticles,
        int sources,
        int ratedSources,
        int unratedSources,
        List<String> unratedSourceNames,
        String state,
        ManagementCoveragePreciseDto precise,
        ManagementCoveragePreciseDto preciseBySource
) {
}
