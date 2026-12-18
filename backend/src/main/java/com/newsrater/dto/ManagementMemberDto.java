package com.newsrater.dto;

public record ManagementMemberDto(
        long membershipId,
        long articleId,
        String headline,
        String publication,
        String publishedAt,
        String state,
        String veto,
        double objectScore,
        double cosine,
        double entityScore,
        double timeScore,
        double lemmaScore,
        double placeScore,
        boolean duplicate
) {
}
