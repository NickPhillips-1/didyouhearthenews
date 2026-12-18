package com.newsrater.dto;

import java.util.List;

/**
 * A page of activity, newest first. nextCursor is null on the last page.
 */
public record ManagementActivityFeedDto(
        List<ManagementActivityItemDto> items,
        String nextCursor
) {
}
