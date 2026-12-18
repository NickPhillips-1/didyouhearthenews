package com.newsrater.dto;

/**
 * One algorithm setting, for technical details. name is the constant or property name.
 */
public record ManagementThresholdDto(
        String name,
        String value
) {
}
