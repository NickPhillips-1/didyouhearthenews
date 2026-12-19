package com.newsrater.dto;

import java.util.List;

/**
 * One collection series. points and previous are the same bucket grid; previous is the window
 * of equal length immediately before. value is null for a bucket with no measurement. changePct
 * is null when the previous window has no comparable total. unavailable is NO_HISTORY when the
 * metric has never been recorded for this scope.
 */
public record ManagementSourceHistoryDto(
        String metric,
        String range,
        String bucket,
        String unit,
        String code,
        boolean available,
        String unavailable,
        Double changePct,
        List<ManagementPointDto> points,
        List<ManagementPointDto> previous
) {
}
