package com.newsrater.ingest;

/** The page cursor matched zero lease rows, so the transaction rolls back. */
public class StaleFenceException extends RuntimeException {

    public StaleFenceException(String message) {
        super(message);
    }
}
