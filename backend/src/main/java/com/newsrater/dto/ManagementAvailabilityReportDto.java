package com.newsrater.dto;

import java.util.List;

/** Status history for the services that record it, plus an explicit gap for the ones that do not. */
public record ManagementAvailabilityReportDto(
        String asOf,
        String rangeLabel,
        List<ManagementAvailabilityDto> services
) {
}
