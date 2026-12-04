package com.newsrater.dto;

public record ClusterMergeRequest(long survivorEventId, long absorbedEventId) {
}
