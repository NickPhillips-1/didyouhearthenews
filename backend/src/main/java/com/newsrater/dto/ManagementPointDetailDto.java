package com.newsrater.dto;

import java.util.List;

/**
 * The stories behind one chart point. stories is the first page; totalStories is the full count.
 */
public record ManagementPointDetailDto(
        String metricCode,
        String at,
        String bucket,
        Double value,
        Long numerator,
        Long sample,
        List<ManagementStoryRowDto> stories,
        long totalStories
) {
}
