package com.newsrater.dto;

/** One recorded step in an article's path. at is null when the row has no timestamp. */
public record ManagementActivityTraceDto(
        String code,
        String at,
        String activityId
) {
}
