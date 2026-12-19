package com.newsrater.dto;

import java.util.List;

/** One activity entry plus the stored records and trace steps behind it. */
public record ManagementActivityDetailDto(
        ManagementActivityItemDto item,
        List<ManagementActivityItemDto> events,
        List<ManagementActivityTraceDto> trace,
        List<ManagementActivityFieldDto> technical
) {
}
