package com.newsrater.ingest;

/** Observation error codes. These are codes, not article text. */
public final class RejectCodes {

    public static final String MISSING_IDENTITY = "MISSING_IDENTITY";
    public static final String BROKEN_URL = "BROKEN_URL";
    public static final String DATE_OUT_OF_RANGE = "DATE_OUT_OF_RANGE";
    public static final String HOST_PATH = "HOST_PATH";

    private RejectCodes() {
    }
}
