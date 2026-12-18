package com.newsrater.dto;

import java.util.List;

public record ManagementActivityPageDto(List<ManagementActivityDto> items, Long nextBefore) {
}
