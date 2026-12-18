package com.newsrater.cluster;

/** One committed {@code cluster.fact_audit} row. Keys are null when the row has none. */
public record ClusterNoted(long auditKey, String action, Long eventKey, Long articleKey, String actor) {
}
