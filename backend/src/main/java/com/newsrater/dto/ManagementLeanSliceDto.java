package com.newsrater.dto;

/** One catalog position on the management mix. {@code pct} is null for untracked. */
public record ManagementLeanSliceDto(
        String id,
        String label,
        long count,
        Integer pct
) {
}
