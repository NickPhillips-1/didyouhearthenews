package com.newsrater.dto;

import java.util.List;

/**
 * One item that needs a person. id is stable ("held-<membershipId>", "borderline-<membershipId>",
 * "similar-<eventId>-<eventId>", "approval-<code>", "rating-<code>"). Items keep their order:
 * flaggedAt ascending. right is null for a news source item. previousAnswer is the last "I'm not
 * sure" or similar answer recorded on this item, or null. answers lists the answers the server accepts.
 * priority is HIGH, MEDIUM, or LOW from the documented impact rules, not a similarity score.
 * Items are ordered by priority, then flaggedAt, then id.
 */
public record ManagementReviewItemDto(
        String id,
        String category,
        String reasonCode,
        String flaggedAt,
        ManagementReviewSideDto left,
        ManagementReviewSideDto right,
        List<String> sharedTerms,
        Double objectScore,
        Double similarity,
        Long membershipId,
        String sourceCode,
        String previousAnswer,
        List<String> answers,
        String priority
) {
}
