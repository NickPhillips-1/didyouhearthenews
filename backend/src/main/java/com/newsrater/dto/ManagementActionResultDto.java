package com.newsrater.dto;

public record ManagementActionResultDto(long actionKey, boolean reversible, String summary) {
}
