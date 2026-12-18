package com.newsrater.dto;

/**
 * One stored version of a feed approval. to is null for the current version.
 */
public record ManagementApprovalChangeDto(
        String feedCode,
        boolean approved,
        boolean enabled,
        String from,
        String to
) {
}
