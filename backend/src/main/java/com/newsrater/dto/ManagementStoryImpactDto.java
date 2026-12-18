package com.newsrater.dto;

import java.util.List;

/**
 * One story before and after a change, as readers would see it. Status after is REMOVED when the
 * story would disappear. coverageBefore and coverageAfter are public bars from BiasDistributionService.
 */
public record ManagementStoryImpactDto(
        String ref,
        String headlineBefore,
        String headlineAfter,
        String statusBefore,
        String statusAfter,
        int articlesBefore,
        int articlesAfter,
        int sourcesBefore,
        int sourcesAfter,
        BiasDistributionDto coverageBefore,
        BiasDistributionDto coverageAfter,
        List<String> sourcesAdded,
        List<String> sourcesRemoved
) {
}
