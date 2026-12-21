package com.newsrater.dto;

import java.time.Instant;

/** One editor-approved statement with its public citation. */
public record EditorialNoteDto(
        Kind kind,
        String text,
        String source,
        String url,
        Instant at,
        boolean primary,
        String imageUrl,
        String alt
) {
    public enum Kind {
        SUMMARY, IMPACT, CONTEXT, FACT, ALLEGATION, DISPUTE, QUESTION, ANALYSIS, UPDATE, CORRECTION, PHOTO
    }
}
