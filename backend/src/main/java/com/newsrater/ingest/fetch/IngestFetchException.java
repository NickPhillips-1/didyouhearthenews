package com.newsrater.ingest.fetch;

/** A refused or failed ingest fetch. The message is a code, not a URL. */
public class IngestFetchException extends RuntimeException {

    public IngestFetchException(String code) {
        super(code);
    }
}
