package com.newsrater.dto;

import java.util.List;

/**
 * Precise percents for one measurement. Rated lists use only rated items. All lists include UNRATED
 * and use every item as the denominator. Shares are null when that denominator is 0. Nothing here
 * moves a remainder onto one side.
 */
public record ManagementCoveragePreciseDto(
        List<ManagementCoverageShareDto> threeRated,
        List<ManagementCoverageShareDto> fiveRated,
        List<ManagementCoverageShareDto> threeAll,
        List<ManagementCoverageShareDto> fiveAll
) {
}
