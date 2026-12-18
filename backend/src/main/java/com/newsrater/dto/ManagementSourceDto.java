package com.newsrater.dto;

public record ManagementSourceDto(
        String code,
        String name,
        boolean approved,
        boolean enabled,
        String domains,
        String catalogBias,
        String proposalBias
) {
}
