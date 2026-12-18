package com.newsrater.dto;

import java.util.List;

/**
 * A page of review items in stable order. nextCursor is null on the last page.
 */
public record ManagementReviewPageDto(
        List<ManagementReviewItemDto> items,
        ManagementReviewCountsDto counts,
        String nextCursor
) {
}
