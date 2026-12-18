package com.newsrater.dto;

/**
 * One collection attempt of one feed. durationMs is null while it runs. newArticles counts articles
 * first stored by this run. failureCode is null when not recorded.
 */
public record ManagementCollectionRunDto(
        long runKey,
        String feedCode,
        String status,
        String startedAt,
        String finishedAt,
        Long durationMs,
        Integer updated,
        Integer unchanged,
        Integer rejected,
        Long newArticles,
        String failureCode
) {
}
