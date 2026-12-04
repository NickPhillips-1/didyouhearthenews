package com.newsrater.cluster;

import java.util.List;

public record ClusterDecision(
        Kind kind,
        Long eventKey,
        String veto,
        ClusterScores scores,
        boolean duplicate,
        List<String> sharedEntities,
        String objectTokens
) {
    public enum Kind {
        ASSIGN, REVIEW, CREATE
    }

    public static final String PLACE = "PLACE";
    public static final String PERSON = "PERSON";
    public static final String DIFFERENT_OBJECT = "DIFFERENT_OBJECT";
    public static final String ACTION = "ACTION";
}
