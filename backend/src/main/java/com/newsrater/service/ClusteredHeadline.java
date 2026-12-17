package com.newsrater.service;

import java.time.Instant;

/**
 * One granted headline copied onto a clustered story. The text is not fetched.
 * {@code imageUrl} is the feed photo already stored for that URL, or null.
 */
public record ClusteredHeadline(String url, String title, Instant publishedAt, String imageUrl) {
}
