package com.newsrater.dto;

import java.util.List;

public record ClusterSplitRequest(long eventId, List<Long> articleKeys) {
}
