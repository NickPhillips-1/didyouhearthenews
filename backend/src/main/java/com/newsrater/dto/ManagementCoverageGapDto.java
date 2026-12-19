package com.newsrater.dto;

/**
 * How many stories in scope have this coverage characteristic. code is no_ratings, one_category,
 * two_categories, three_categories, has_unrated, or high_concentration. A story can be in more than one.
 */
public record ManagementCoverageGapDto(String code, int stories) {
}
