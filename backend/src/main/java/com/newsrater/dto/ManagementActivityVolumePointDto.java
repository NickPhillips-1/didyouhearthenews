package com.newsrater.dto;

/** One chart bucket. value is the selected metric's underlying count. grouped is null when grouping does not apply. */
public record ManagementActivityVolumePointDto(
        String at,
        long automatic,
        long manual,
        long value,
        Long grouped
) {
}
