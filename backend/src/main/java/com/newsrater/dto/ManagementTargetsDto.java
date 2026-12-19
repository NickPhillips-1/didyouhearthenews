package com.newsrater.dto;

/**
 * Optional performance targets. A null field is not configured. Nothing here is a measured result,
 * and an unset target is never treated as a pass.
 */
public record ManagementTargetsDto(
        Double precision,
        Double recall,
        Double f1,
        Double maxIncorrectGrouping,
        Double maxMissedConnection,
        Double maxCorrectionRate
) {
}
