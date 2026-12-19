package com.newsrater.dto;

import java.util.List;

/**
 * Completed reviews, newest first. nextCursor is null on the last page.
 */
public record ManagementReviewHistoryPageDto(
        List<ManagementReviewHistoryItemDto> items,
        String nextCursor
) {
}
