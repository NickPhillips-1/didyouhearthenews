package com.newsrater.dto;

/** One outlet headline for a Left, Center, or Right column on the home list. */
public record SideHeadlineDto(
        String side,
        String outletName,
        String title
) {
}
