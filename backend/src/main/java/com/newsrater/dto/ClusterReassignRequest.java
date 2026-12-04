package com.newsrater.dto;

public record ClusterReassignRequest(long membershipId, long destinationEventId) {
}
