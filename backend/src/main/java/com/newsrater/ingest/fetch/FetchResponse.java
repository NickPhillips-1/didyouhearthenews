package com.newsrater.ingest.fetch;

public record FetchResponse(
        int status, byte[] body, String etag, String lastModified, String finalUrl, String retryAfter) {

    public FetchResponse(int status, byte[] body, String etag, String lastModified, String finalUrl) {
        this(status, body, etag, lastModified, finalUrl, null);
    }

    public boolean notModified() {
        return status == 304;
    }
}
