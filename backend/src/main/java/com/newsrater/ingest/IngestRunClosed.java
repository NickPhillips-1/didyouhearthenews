package com.newsrater.ingest;

import java.time.Instant;

/**
 * A collection run closed. {@code newArticles} counts articles this run stored first.
 * Published inside the closing transaction; listeners that send data wait for its commit.
 */
public record IngestRunClosed(
        long runKey, String sourceCode, String status, int newArticles, String failureCode, Instant closedAt) {
}
