package com.newsrater.cluster;

/** The decision {@link ClusterEngine#decide} already made, plus every candidate it scored. */
public record ClusterTrace(ClusterDecision decision, java.util.List<ClusterCandidate> candidates) {
}
