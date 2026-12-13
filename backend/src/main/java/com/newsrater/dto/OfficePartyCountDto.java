package com.newsrater.dto;

/**
 * Seated voting members of one roster party. {@code party} is the official label,
 * or {@code Not listed} when the roster left it blank. This is not a caucus.
 */
public record OfficePartyCountDto(
        String party,
        int count
) {
}
