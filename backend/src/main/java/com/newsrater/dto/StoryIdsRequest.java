package com.newsrater.dto;

import java.util.List;

/** Story ids a reader has opened. Missing, hidden, and unknown ids are skipped. */
public record StoryIdsRequest(List<Long> ids) {
}
