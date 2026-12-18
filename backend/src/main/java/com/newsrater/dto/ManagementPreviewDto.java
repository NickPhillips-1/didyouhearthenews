package com.newsrater.dto;

public record ManagementPreviewDto(
        String action,
        BiasDistributionDto before,
        BiasDistributionDto after,
        BiasDistributionDto otherBefore,
        BiasDistributionDto otherAfter,
        String summary
) {
}
