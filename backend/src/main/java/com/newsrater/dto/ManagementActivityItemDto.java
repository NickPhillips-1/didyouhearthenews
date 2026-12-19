package com.newsrater.dto;

/**
 * One activity entry. The UI writes the sentence from type plus these fields; the server sends no
 * prose. id is stable. automatic is false for an administrator action, and actor is then the account
 * email. count is set when one entry stands for several articles. related is the number of stored
 * records combined into a grouped entry, and is null when the entry is a single record.
 * previousValue and updatedValue are the stored values, never a reconstructed history.
 * severity is ERROR, WARNING, or null. correlationId and jobId are null when they were not recorded.
 */
public record ManagementActivityItemDto(
        String id,
        String type,
        String category,
        String at,
        boolean automatic,
        String actor,
        String storyRef,
        Long storyId,
        String storyHeadline,
        Long articleId,
        String articleHeadline,
        String sourceName,
        Long count,
        String previousValue,
        String updatedValue,
        String severity,
        String reason,
        String correlationId,
        String jobId,
        String algorithmVersion,
        Integer related,
        Integer sources,
        String entityType,
        String service,
        String sourceCode
) {

    /** An entry whose newer fields were not recorded. */
    public static ManagementActivityItemDto of(
            String id,
            String type,
            String category,
            String at,
            boolean automatic,
            String actor,
            String storyRef,
            Long storyId,
            String storyHeadline,
            Long articleId,
            String articleHeadline,
            String sourceName,
            Long count,
            String previousValue,
            String updatedValue) {
        return new ManagementActivityItemDto(
                id, type, category, at, automatic, actor, storyRef, storyId, storyHeadline,
                articleId, articleHeadline, sourceName, count, previousValue, updatedValue,
                null, null, null, null, null, null, null, null, null, null);
    }

    public ManagementActivityItemDto with(
            String severity,
            String reason,
            String correlationId,
            String jobId,
            String algorithmVersion,
            Integer related,
            Integer sources,
            String entityType,
            String service,
            String sourceCode) {
        return new ManagementActivityItemDto(
                id, type, category, at, automatic, actor, storyRef, storyId, storyHeadline,
                articleId, articleHeadline, sourceName, count, previousValue, updatedValue,
                severity, reason, correlationId, jobId, algorithmVersion, related, sources,
                entityType, service, sourceCode);
    }
}
