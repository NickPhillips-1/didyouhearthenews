package com.newsrater.dto;

/** Confirmation for a retry. confirm must be RETRY. jobId is the failed collection run, when retrying one. */
public record ManagementHealthRetryRequest(
        String confirm,
        String jobId
) {
}
