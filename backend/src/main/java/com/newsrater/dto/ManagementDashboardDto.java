package com.newsrater.dto;

import java.util.List;

/**
 * The Overview page. readOnly is true while news-rater.flags.management-writes is false.
 * attention is empty when nothing needs attention. recent is the newest ten activity items.
 */
public record ManagementDashboardDto(
        String asOf,
        boolean readOnly,
        ManagementSiteDto site,
        List<ManagementAttentionDto> attention,
        ManagementCoverageDto coverage,
        ManagementGroupingSummaryDto grouping,
        List<ManagementActivityItemDto> recent
) {
}
