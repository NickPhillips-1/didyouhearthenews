package com.newsrater.dto;

import java.util.List;

/**
 * One news source in full.
 */
public record ManagementNewsSourceDetailDto(
        ManagementNewsSourceDto source,
        List<ManagementFeedDto> feeds,
        List<ManagementRatingDto> ratings,
        List<ManagementStoryArticleDto> recentArticles,
        List<ManagementCollectionRunDto> recentRuns,
        List<ManagementApprovalChangeDto> approvalHistory,
        List<ManagementRatingChangeDto> ratingHistory
) {
}
