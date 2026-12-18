package com.newsrater.dto;

/**
 * The political classification of one website. lean is null when unrated. proposedLean is the latest
 * non-abstain lean proposal (not a measurement), or null; the UI hides it when null.
 */
public record ManagementRatingDto(
        String domain,
        String outletName,
        String lean,
        String leanSource,
        String proposedLean
) {
}
