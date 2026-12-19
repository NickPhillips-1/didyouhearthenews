package com.newsrater.dto;

/**
 * One bar of the story-size histogram. code is a ManagementSizeBinCode. maxSize is null for the open
 * top bin. stories is a count of groups opened in the window, not a verified accuracy.
 */
public record ManagementSizeBinDto(
        String code,
        int minSize,
        Integer maxSize,
        long stories
) {
}
