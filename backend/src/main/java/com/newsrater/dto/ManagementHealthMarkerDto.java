package com.newsrater.dto;

/** A failure mark on a health chart. label is plain English. */
public record ManagementHealthMarkerDto(
        String at,
        String label
) {
}
