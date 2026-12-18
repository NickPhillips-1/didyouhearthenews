package com.newsrater.dto;

/**
 * Counts for each News sources tab.
 */
public record ManagementSourceCountsDto(
        long all,
        long approved,
        long waiting,
        long disabled,
        long unrated,
        long possibleDuplicates
) {
}
