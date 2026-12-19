package com.newsrater.dto;

/** One technical field. name is a code. value is a stored id, version, or code, never a secret. */
public record ManagementActivityFieldDto(
        String name,
        String value
) {
}
