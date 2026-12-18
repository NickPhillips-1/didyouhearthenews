package com.newsrater.ingest;

/** A fetched page has committed. Clustering listens; ingest does not import that package. */
public record IngestPageApplied(String sourceCode) {
}
