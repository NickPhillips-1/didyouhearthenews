package com.newsrater.dto;

import java.util.List;

/**
 * A page of published stories in the current scope. site is that scope, not only the rows on this page.
 * byStory gives each included story equal weight. gaps ignore the gap filter so the counts stay put
 * when one is selected. sources ignore the source filter so another source can be selected.
 */
public record ManagementCoveragePageDto(
        List<ManagementCoverageRowDto> items,
        int page,
        int size,
        long total,
        ManagementCoverageDto site,
        ManagementCoverageCensusDto census,
        ManagementCoveragePreciseDto byStory,
        int includedStories,
        int omittedStories,
        List<ManagementCoverageGapDto> gaps,
        List<ManagementCoverageSourceDto> sources
) {
}
