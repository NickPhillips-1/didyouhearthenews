package com.newsrater.management;

/**
 * A Management change that wrote no {@code cluster.fact_audit} row: a headline edit, hiding, publishing,
 * a lean change, or an alert. Sent to open Management pages after the transaction commits.
 */
public record ManagementChanged(String type, String category, String storyRef, Long articleId, String sourceCode) {
}
