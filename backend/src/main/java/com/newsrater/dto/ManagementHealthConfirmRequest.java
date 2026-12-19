package com.newsrater.dto;

/** Confirmation for a health check. confirm must be CHECK. */
public record ManagementHealthConfirmRequest(
        String confirm
) {
}
