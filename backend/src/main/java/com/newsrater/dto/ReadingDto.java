package com.newsrater.dto;

import java.time.Instant;

/** Public list metadata, built from the same visible article rows as the detail. */
public record ReadingDto(
        String origin,
        int publicationCount,
        int ratedPublicationCount,
        Instant latestReportAt,
        Instant developmentAt,
        boolean hasImpact,
        boolean hasEvidence,
        boolean headlineOnly,
        String summary,
        String source,
        String url,
        String imageSource,
        String imageArticleUrl,
        EditorialNoteDto photo
) {}
