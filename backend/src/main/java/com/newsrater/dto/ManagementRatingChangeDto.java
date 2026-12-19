package com.newsrater.dto;

/**
 * One saved review of a publication's political rating. lean is null when the review left it unrated.
 */
public record ManagementRatingChangeDto(
        String lean,
        String evidenceUrl,
        String note,
        String reviewedAt,
        String actor
) {
}
