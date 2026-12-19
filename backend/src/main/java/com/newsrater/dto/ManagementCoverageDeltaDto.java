package com.newsrater.dto;

/**
 * Percentage-point change for one category between the first and last recorded point in the range.
 * points is null when either end has no rated data. lean uses the same codes as a coverage share,
 * plus LEFT_GROUP and RIGHT_GROUP for the folded three-way sides.
 */
public record ManagementCoverageDeltaDto(String lean, Double points) {
}
