package com.newsrater.office;

import com.newsrater.ingest.fetch.FetchResponse;
import java.util.Map;

/** One HTTPS GET of an official roster. */
public interface OfficeFetch {

    FetchResponse get(String url, Map<String, String> headers);
}
