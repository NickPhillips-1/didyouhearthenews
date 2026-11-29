package com.newsrater.dto;

/** One rated outlet counted on the coverage bar. */
public record RatedSourceDto(
        String side,
        String outletName
) {
}
