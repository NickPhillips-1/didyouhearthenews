package com.newsrater.dto;

/**
 * One chart point. at is the ISO-8601 start of the bucket. value is null when the bucket has
 * no data (draw a gap, never a zero). numerator is set for ratio and average metrics. sample is
 * how many items the value is based on, or null for plain counts. backfilled is true when the
 * point was computed later from timestamped records rather than measured at the time.
 */
public record ManagementPointDto(
        String at,
        Double value,
        Long numerator,
        Long sample,
        boolean backfilled
) {
}
