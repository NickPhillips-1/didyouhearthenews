package com.newsrater.dto;

/**
 * A suggested change. MAY_BELONG is an article held for this story or a near candidate. MAY_NOT_BELONG
 * is an automatic member flagged by the borderline rule. otherStoryRef is where the article is now.
 */
public record ManagementSuggestionDto(
        String kind,
        Long articleId,
        Long membershipId,
        String headline,
        String sourceName,
        String publishedAt,
        String reasonCode,
        Double objectScore,
        Double similarity,
        String otherStoryRef
) {
}
