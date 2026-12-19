package com.newsrater.dto;

/**
 * One stored review verdict. Rows are never rewritten: a later decision is a new row, and
 * reversedAt is set when an undo marks this one. category, answer, and originalDecision are
 * codes. headline is the stored headline, or empty when none was stored. algorithmVersion is
 * null when the decision predates version recording.
 */
public record ManagementReviewHistoryItemDto(
        long id,
        String category,
        String reviewItem,
        String headline,
        String storyRef,
        String originalDecision,
        String answer,
        boolean correctionApplied,
        String occurredAt,
        String algorithmVersion,
        String note,
        String reversedAt
) {
}
