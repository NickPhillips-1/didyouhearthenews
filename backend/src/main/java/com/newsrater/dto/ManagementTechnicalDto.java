package com.newsrater.dto;

import java.util.List;

/**
 * Expandable technical section of a story. eventId is the internal group id.
 */
public record ManagementTechnicalDto(
        Long eventId,
        String algorithmVersion,
        String embedderVersion,
        List<ManagementThresholdDto> thresholds,
        List<ManagementDecisionDto> decisions
) {
}
