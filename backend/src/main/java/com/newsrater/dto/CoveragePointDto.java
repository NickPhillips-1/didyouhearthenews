package com.newsrater.dto;

/** A lead sentence from one outlet, linked back to that article. */
public record CoveragePointDto(
        String side,
        String outletName,
        String text,
        String url
) {
}
