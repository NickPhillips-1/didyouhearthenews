package com.newsrater.dto;

import java.util.List;

/**
 * One health chart. points use null for a bucket with no measurements, never a fabricated zero.
 * previous aligns by index with points. Percentile fields are null when fewer than 20 measurements
 * exist. They are computed from the pooled samples, not by averaging bucket percentiles.
 */
public record ManagementHealthSeriesDto(
        String service,
        String metric,
        String range,
        String unit,
        String bucket,
        List<ManagementPointDto> points,
        List<ManagementPointDto> previous,
        Double current,
        Double previousTotal,
        Double change,
        Double p50,
        Double p95,
        Double p99,
        Integer percentileSample,
        String note,
        List<ManagementHealthMarkerDto> incidents
) {
}
