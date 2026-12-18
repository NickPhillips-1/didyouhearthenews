package com.newsrater.dto;

import java.util.List;

/**
 * One actionable issue. code is a ManagementAttentionCode and drives the copy. count is the number
 * of items affected. since is when the oldest affected item started, or null. exampleRefs are up to
 * three story refs or news source codes. target and targetFilter say which page and filter to open.
 */
public record ManagementAttentionDto(
        String code,
        String severity,
        long count,
        String since,
        List<String> exampleRefs,
        String target,
        String targetFilter
) {
}
