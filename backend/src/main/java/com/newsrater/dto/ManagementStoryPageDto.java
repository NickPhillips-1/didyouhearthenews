package com.newsrater.dto;

import java.util.List;

/**
 * A server-side page of stories. page is zero-based.
 */
public record ManagementStoryPageDto(
        List<ManagementStoryRowDto> items,
        int page,
        int size,
        long total,
        ManagementStoryCountsDto counts
) {
}
