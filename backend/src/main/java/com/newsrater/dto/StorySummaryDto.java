package com.newsrater.dto;

import com.newsrater.model.Story;
import java.time.Instant;
import java.util.List;

/** Lightweight story row for the home list. */
public record StorySummaryDto(
        Long id,
        String title,
        Instant createdAt,
        int articleCount,
        BiasDistributionDto distribution,
        String imageUrl,
        String summary,
        List<CoveragePointDto> difference,
        List<RatedSourceDto> sources,
        List<SideHeadlineDto> sides,
        ReadingDto reading
) {
    public static StorySummaryDto from(
            Story story,
            BiasDistributionDto distribution,
            String imageUrl,
            String summary,
            List<CoveragePointDto> difference,
            List<RatedSourceDto> sources,
            List<SideHeadlineDto> sides,
            ReadingDto reading) {
        return new StorySummaryDto(
                story.getId(),
                story.getTitle(),
                story.getCreatedAt(),
                story.getArticles().size(),
                distribution,
                imageUrl,
                summary,
                difference,
                sources,
                sides,
                reading
        );
    }
}
