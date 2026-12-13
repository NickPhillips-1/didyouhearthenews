package com.newsrater.office;

/** One seated person from an official roster. {@code party}, place, {@code since}, and image may be null. */
public record ParsedHolder(
        String id,
        String source,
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
