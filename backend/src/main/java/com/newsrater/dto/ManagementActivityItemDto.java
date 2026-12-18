package com.newsrater.dto;

/**
 * One activity entry. The UI writes the sentence from type plus these fields; the server sends no
 * prose. id is stable and sortable within its source table. automatic is false for an administrator
 * action, and actor is then the account email. count is set when one entry stands for several
 * articles. previousValue and updatedValue are set for edits.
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
        String updatedValue
) {
}
