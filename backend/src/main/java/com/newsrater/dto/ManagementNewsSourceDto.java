package com.newsrater.dto;

import java.util.List;

/**
 * One publication (ingest publisher), not one feed. websites are its stored domains. lean is the
 * publication's counted lean, or null when unrated. approval is APPROVED, WAITING, or REJECTED.
 * collecting is true when a current feed is approved and enabled.
 *
 * articlesCollected counts stored copies. articlesPublished counts public articles whose collected
 * copy belongs to this publication. articlesAttributed counts public articles matched only by
 * website, which are not collected copies. articlesDiscovered, duplicatesSkipped, and
 * articlesRejected are null when collection never recorded item outcomes. articlesUnpublished
 * counts collected copies that sit on a hidden story. contributionPct is this publication's share
 * of public articles, null when the site has none. Rates are null when the denominator is zero.
 * sparkline is daily collected counts for recent days the publication existed, empty when there
 * is no collected article.
 */
public record ManagementNewsSourceDto(
        String code,
        String name,
        List<String> websites,
        String lean,
        String leanSource,
        String approval,
        boolean collecting,
        int feeds,
        long articlesCollected,
        long articlesPublished,
        String lastArticleAt,
        String health,
        String lastSuccessAt,
        long failuresLast24h,
        List<String> possibleDuplicates,
        Long articlesDiscovered,
        Long duplicatesSkipped,
        Long articlesRejected,
        long articlesAttributed,
        long articlesUnpublished,
        long distinctStories,
        Integer contributionPct,
        Integer duplicateRatePct,
        Integer failureRatePct,
        Integer pollIntervalSeconds,
        String lastAttemptAt,
        String nextCollectionAt,
        List<Long> sparkline
) {
}
