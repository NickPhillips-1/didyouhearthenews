package com.newsrater.dto;

import java.util.List;

/**
 * System health. processes are in ManagementProcessCode order. summary is derived from those
 * processes. incidents are open problems and recent resolved ones. infrastructure lists only
 * readings this process actually takes.
 */
public record ManagementHealthDto(
        String asOf,
        List<ManagementProcessDto> processes,
        ManagementHealthSummaryDto summary,
        ManagementReviewQueueDto review,
        List<ManagementIncidentDto> incidents,
        List<ManagementInfraDto> infrastructure
) {
}
