package com.newsrater.dto;

import java.util.List;

/**
 * A page of news sources, plus the political composition of every registered source and of the
 * approved ones. Percents on those compositions are of rated publications.
 */
public record ManagementSourcePageDto(
        List<ManagementNewsSourceDto> items,
        int page,
        int size,
        long total,
        ManagementSourceCountsDto counts,
        ManagementSourceCompositionDto allSources,
        ManagementSourceCompositionDto approvedSources
) {
}
