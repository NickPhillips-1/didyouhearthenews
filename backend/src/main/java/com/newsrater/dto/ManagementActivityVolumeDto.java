package com.newsrater.dto;

import java.util.List;

/**
 * Activity volume. total is the underlying count for the selected metric in the window.
 * previousTotal is the same metric over the previous window of equal length, or null for all history.
 */
public record ManagementActivityVolumeDto(
        String metric,
        String range,
        String bucket,
        long total,
        Long previousTotal,
        List<ManagementActivityVolumePointDto> points
) {
}
