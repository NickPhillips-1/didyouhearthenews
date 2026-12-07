package com.newsrater.watch;

import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import org.springframework.stereotype.Component;

/** YouTube Atom feeds go through the same HTTPS client as the news ingest. */
@Component
public class HttpsWatchFetch implements WatchFetch {

    private final HttpsFetchClient client;

    public HttpsWatchFetch(HttpsFetchClient client) {
        this.client = client;
    }

    @Override
    public FetchResponse get(String url) {
        return client.get(url, null, null);
    }
}
