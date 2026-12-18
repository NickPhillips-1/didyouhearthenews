package com.newsrater.dto;

import java.util.List;

public record ManagementArticleDto(
        long articleId,
        String headline,
        String publication,
        String publishedAt,
        Long eventId,
        String storyHeadline,
        String decision,
        String decidedAt,
        String rule,
        Long elapsedMs,
        List<ManagementCandidateDto> candidates,
        boolean traceAvailable
) {
}
