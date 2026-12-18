package com.newsrater.dto;

import java.util.List;

/**
 * One publication (ingest publisher), not one feed. websites are its stored domains. lean is the
 * counted lean of its articles, or null when unrated. approval is APPROVED when any current feed is
 * approved. collecting is true when any current feed is enabled. possibleDuplicates are codes of other
 * publications that share a normalized website or name.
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
        List<String> possibleDuplicates
) {
}
