package com.newsrater.service;

import java.time.Instant;

/** One granted headline copied onto a clustered story. The text is not fetched. */
public record ClusteredHeadline(String url, String title, Instant publishedAt) {
}
