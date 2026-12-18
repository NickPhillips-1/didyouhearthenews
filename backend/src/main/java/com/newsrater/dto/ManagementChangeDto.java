package com.newsrater.dto;

/**
 * One recorded change, automatic or administrative. id is the change key used by undo. actor is the
 * administrator email, or null for an automatic change.
 */
public record ManagementChangeDto(
        long id,
        String kind,
        String actor,
        boolean automatic,
        String at,
        String previousValue,
        String updatedValue,
        String reason,
        Long articleId,
        String storyRef,
        boolean reversible,
        boolean reversed
) {
}
