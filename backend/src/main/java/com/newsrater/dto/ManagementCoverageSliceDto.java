package com.newsrater.dto;

import java.util.List;

/**
 * One of the five leans. count is articles (or unique news sources in the by-source view).
 * pct is an integer percent of rated items, nested inside the three-way percents, 0 when count is 0,
 * and null only when nothing is rated. sources are the news source names counted in this lean.
 */
public record ManagementCoverageSliceDto(
        String lean,
        int count,
        Integer pct,
        List<String> sources
) {
}
