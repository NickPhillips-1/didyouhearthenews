package com.newsrater.dto;

import java.util.List;

/**
 * One story in full. publicStory is exactly what StoryService.get returns to a reader and is null
 * when readers cannot open the story. coverage is computed from those same public articles.
 */
public record ManagementStoryDetailDto(
        ManagementStoryRowDto story,
        StoryDto publicStory,
        ManagementCoverageDto coverage,
        List<ManagementStoryArticleDto> articles,
        ManagementEvidenceDto evidence,
        List<ManagementSuggestionDto> suggestions,
        List<ManagementChangeDto> history,
        ManagementStoryActionsDto actions
) {
}
