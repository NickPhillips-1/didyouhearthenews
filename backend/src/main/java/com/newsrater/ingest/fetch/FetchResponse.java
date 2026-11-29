package com.newsrater.ingest.fetch;

public record FetchResponse(int status, byte[] body, String etag, String lastModified, String finalUrl) {

    public boolean notModified() {
        return status == 304;
    }
}
