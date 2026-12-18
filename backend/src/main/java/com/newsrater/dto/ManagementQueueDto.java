package com.newsrater.dto;

import java.util.List;

public record ManagementQueueDto(String accuracyNote, List<ManagementQueueItemDto> items) {
}
