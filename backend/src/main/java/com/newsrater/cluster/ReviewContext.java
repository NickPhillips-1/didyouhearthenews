package com.newsrater.cluster;

/**
 * Where an administrator verdict came from. {@code actionKey} links it to the Management change row,
 * {@code reviewItem} and {@code answer} to the Needs review item that was answered.
 */
public record ReviewContext(Long actionKey, String origin, String reviewItem, String answer, String note) {

    /** The legacy review queue and Management action endpoints. */
    public static final String REVIEW_QUEUE = "REVIEW_QUEUE";

    public static ReviewContext queue() {
        return new ReviewContext(null, REVIEW_QUEUE, null, null, null);
    }
}
