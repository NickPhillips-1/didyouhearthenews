package com.newsrater.dto;

public record ManagementCandidateDto(
        Long eventId,
        int rank,
        boolean chosen,
        double objectScore,
        double cosine,
        double entityScore,
        double timeScore,
        double lemmaScore,
        double placeScore,
        int contentOverlap,
        boolean identical,
        boolean assign,
        boolean hold,
        String veto,
        boolean duplicate,
        Long elapsedMs
) {
}
