package com.newsrater.dto;

import java.util.List;

/**
 * Historical political coverage. basis is recorded (snapshots stored at the time) or current_ratings
 * (today's publication ratings). liveOnly is true when only the current reading exists. unavailable is
 * NOT_RECORDED or NOT_ENOUGH_DATA, or null. method is precise-v1. change compares the first and last
 * point and is empty when that comparison does not exist.
 */
public record ManagementCoverageHistoryDto(
        String metric,
        String range,
        String basis,
        String view,
        String base,
        String method,
        boolean liveOnly,
        String unavailable,
        List<ManagementCoverageHistoryPointDto> points,
        List<ManagementCoverageDeltaDto> change
) {
}
