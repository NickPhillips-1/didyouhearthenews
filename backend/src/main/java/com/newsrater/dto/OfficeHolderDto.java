package com.newsrater.dto;

/**
 * One person who holds office today. {@code party} is the official roster label, or null.
 * This is not an outlet lean and has no left, center, or right percent.
 */
public record OfficeHolderDto(
        String id,
        String body,
        String office,
        String name,
        String party,
        String state,
        String district,
        String since,
        String imageUrl
) {
}
