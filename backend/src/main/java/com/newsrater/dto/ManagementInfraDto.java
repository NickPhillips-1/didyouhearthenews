package com.newsrater.dto;

/**
 * One infrastructure reading. status uses the process vocabulary, or null when this row is a gauge
 * rather than a health verdict. text is already in plain English. at is when the reading was taken.
 */
public record ManagementInfraDto(
        String label,
        String status,
        String text,
        String detail,
        String at
) {
}
