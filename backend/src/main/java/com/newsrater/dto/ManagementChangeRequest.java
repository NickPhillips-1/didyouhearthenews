package com.newsrater.dto;

import java.util.List;

/**
 * Body of a preview or an apply. kind is a ManagementChangeKind. storyRef is the story the change is
 * made on. articleId is the collected-article key for single-article changes. targetStoryRef is the
 * destination of a move, or the story absorbed by a combine. articleIds are the articles that leave
 * in a separate. headline is the new headline for EDIT_HEADLINE. reason is required on apply.
 * origin says which page sent it.
 */
public record ManagementChangeRequest(
        String kind,
        String storyRef,
        Long articleId,
        String targetStoryRef,
        List<Long> articleIds,
        String headline,
        String reason,
        String origin
) {
}
