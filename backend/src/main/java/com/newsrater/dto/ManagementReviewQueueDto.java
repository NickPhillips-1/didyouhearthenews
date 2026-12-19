package com.newsrater.dto;

/** Human review. waiting is a counted queue. oldestMs is null when the queue is empty or the age was not stored. */
public record ManagementReviewQueueDto(
        long waiting,
        Long oldestMs
) {
}
