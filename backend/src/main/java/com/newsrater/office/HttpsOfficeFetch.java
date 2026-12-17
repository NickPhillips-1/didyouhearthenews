package com.newsrater.office;

import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Official roster pages go through the same HTTPS client as the news ingest. */
@Component
public class HttpsOfficeFetch implements OfficeFetch {

    private final HttpsFetchClient client;

    public HttpsOfficeFetch(HttpsFetchClient client) {
        this.client = client;
    }

    @Override
    public FetchResponse get(String url, Map<String, String> headers) {
        return client.get(url, null, null, headers);
    }
}
