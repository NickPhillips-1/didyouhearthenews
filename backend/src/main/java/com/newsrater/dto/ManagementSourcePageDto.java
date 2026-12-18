package com.newsrater.dto;

import java.util.List;

/**
 * A page of news sources.
 */
public record ManagementSourcePageDto(
        List<ManagementNewsSourceDto> items,
        int page,
        int size,
        long total,
        ManagementSourceCountsDto counts
) {
}
