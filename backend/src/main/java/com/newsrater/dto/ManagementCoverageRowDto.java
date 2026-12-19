package com.newsrater.dto;

/**
 * One story on the Political coverage page. ref is the story ref used by /stories/{ref}.
 */
public record ManagementCoverageRowDto(
        String ref,
        Long storyId,
        String headline,
        String updatedAt,
        ManagementCoverageDto coverage,
        int categories,
        Double completeness,
        boolean concentrated,
        String topSource
) {
}
