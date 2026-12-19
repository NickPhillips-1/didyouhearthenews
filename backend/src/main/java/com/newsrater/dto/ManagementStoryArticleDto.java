package com.newsrater.dto;

import java.util.List;

/**
 * One article associated with a story, in any state. articleId is the collected-article key and is
 * null for a pasted article; publicArticleId is set while the article is on the public story. lean is
 * the lean that counted it (null when unrated) and leanSource says where it came from. decision is the
 * algorithm's original decision, kept even after a correction. reasonCode says why it is here.
 */
public record ManagementStoryArticleDto(
        Long articleId,
        Long membershipId,
        Long publicArticleId,
        String headline,
        String url,
        String sourceCode,
        String sourceName,
        String domain,
        String publishedAt,
        String collectedAt,
        String lean,
        String leanSource,
        String state,
        boolean onWebsite,
        boolean duplicateCopy,
        String decision,
        boolean decidedAutomatically,
        String decidedAt,
        String reasonCode,
        List<String> sharedTerms,
        String storyRef
) {
}
