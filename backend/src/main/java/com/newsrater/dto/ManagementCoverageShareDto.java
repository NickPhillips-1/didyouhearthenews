package com.newsrater.dto;

/**
 * One political category. lean is LEFT, LEAN_LEFT, CENTER, LEAN_RIGHT, RIGHT, or UNRATED.
 * count is articles, unique news sources, or stories, matching the measurement that produced share.
 * share is the precise percent of the denominator, null when the denominator is 0. It is not rounded.
 */
public record ManagementCoverageShareDto(String lean, int count, Double share) {
}
