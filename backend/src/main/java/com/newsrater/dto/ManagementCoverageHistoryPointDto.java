package com.newsrater.dto;

/**
 * One historical reading. Category fields are precise percents for distribution, or counts for volume.
 * left and right are the outer leans. leftGroup and rightGroup fold Lean left into Left and Lean right
 * into Right. value is rating completeness for that metric and null otherwise. A null category is a
 * gap, not a zero. sample is the denominator. backfilled is false: these points are stored snapshots.
 */
public record ManagementCoverageHistoryPointDto(
        String at,
        Double left,
        Double leanLeft,
        Double center,
        Double leanRight,
        Double right,
        Double leftGroup,
        Double rightGroup,
        Double unrated,
        Double value,
        int sample,
        boolean backfilled
) {
}
