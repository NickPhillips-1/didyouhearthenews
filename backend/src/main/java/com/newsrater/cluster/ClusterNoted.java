package com.newsrater.cluster;

/** An audit row committed. The management stream sends it after the transaction. */
public record ClusterNoted(long auditKey, String action) {
}
