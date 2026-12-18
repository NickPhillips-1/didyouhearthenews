package com.newsrater.dto;

import java.util.List;

/**
 * A page of published stories with their coverage, plus the whole-site coverage in site.
 */
public record ManagementCoveragePageDto(
        List<ManagementCoverageRowDto> items,
        int page,
        int size,
        long total,
        ManagementCoverageDto site
) {
}
