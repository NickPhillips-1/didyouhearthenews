package com.newsrater.dto;

import java.util.List;

/**
 * One change in performance. status is WORTH_CHECKING or NEEDS_ATTENTION. clearedAt is null while it
 * is open. versionBefore and versionAfter are set when the algorithm version changed in the window.
 */
public record ManagementAlertDto(
        long id,
        String metricCode,
        String category,
        String status,
        String startedAt,
        String lastSeenAt,
        String clearedAt,
        Double previousValue,
        Double currentValue,
        Long previousSample,
        Long currentSample,
        Long affectedArticles,
        List<ManagementFactorDto> factors,
        List<String> exampleStoryRefs,
        String versionBefore,
        String versionAfter
) {
}
