package com.newsrater.dto;

import java.util.List;

public record ManagementOverviewDto(
        ManagementKpiDto kpis,
        ManagementBriefDto brief,
        List<ManagementStageDto> stages,
        boolean writesEnabled
) {
}
