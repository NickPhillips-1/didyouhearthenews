package com.newsrater.dto;

/**
 * The JSON data of one server-sent event named "change" on /api/management/events. seq is the
 * cluster audit key when the event came from that table, else 0. type and category match the activity
 * feed. The client refetches only what the event touches.
 */
public record ManagementLiveEventDto(
        long seq,
        String type,
        String category,
        String at,
        String storyRef,
        Long articleId,
        String sourceCode
) {
}
