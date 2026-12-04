package com.newsrater.cluster;

public record ClusterScores(
        double objectScore,
        double cosine,
        double entityScore,
        double timeScore,
        double lemmaScore,
        double placeScore
) {
    public static ClusterScores zeros() {
        return new ClusterScores(0, 0, 0, 0, 0, 0);
    }
}
