package com.newsrater.dto;

/**
 * The baseline a comparison asked for, and the part of it that was actually measured.
 * method is ROLLING, PREVIOUS, VERSION, or BENCHMARK. methodology names how the numbers were formed.
 * versionScope is ONE, MIXED, or NONE. complete is false when the measured span is shorter than the
 * requested span, so a partial history is never reported as a full baseline.
 */
public record ManagementBaselineDto(
        String method,
        String methodology,
        String requestedFrom,
        String requestedTo,
        String measuredFrom,
        String measuredTo,
        long requestedDays,
        long measuredDays,
        long observations,
        boolean complete,
        String versionScope,
        String versionId
) {
}
