package com.newsrater.dto;

/** Result of a health action. outcome is DONE, ALREADY_RUNNING, or REJECTED. */
public record ManagementHealthActionResultDto(
        String outcome,
        String message,
        String jobId
) {
}
