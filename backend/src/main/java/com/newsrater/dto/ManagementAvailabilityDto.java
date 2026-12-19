package com.newsrater.dto;

import java.util.List;

/**
 * Availability for one service over the recent window. availability is successful monitored time
 * divided by all monitored time, and is null when nothing was monitored. gapSeconds is time with
 * no telemetry and is not counted as uptime.
 */
public record ManagementAvailabilityDto(
        String service,
        Double availability,
        Long monitoredSeconds,
        Long gapSeconds,
        String note,
        List<ManagementAvailabilityIntervalDto> intervals
) {
}
