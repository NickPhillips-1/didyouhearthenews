package com.newsrater.cluster;

/** One candidate scored by the existing loop. Rank 1 is the first candidate, not the chosen summary. */
public record ClusterCandidate(
        long eventKey,
        int rank,
        boolean chosen,
        ClusterScores scores,
        int contentOverlap,
        boolean identical,
        boolean assign,
        boolean hold,
        String veto,
        boolean duplicate
) {
}
