package com.newsrater.watch;

import com.newsrater.ingest.fetch.FetchResponse;

/** One HTTPS GET of a public series feed. */
public interface WatchFetch {

    FetchResponse get(String url);
}
