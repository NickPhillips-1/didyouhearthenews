package com.newsrater.cluster;

import java.util.Set;

/**
 * A reviewer's yes or no for the subject of one held article, remembered on that story.
 * {@code ACCEPT} can assign a later headline with the same subject. {@code REJECT} keeps it off.
 */
public record ObjectLesson(String polarity, String lemma, Set<String> objectTokens) {

    public static final String ACCEPT = "ACCEPT";
    public static final String REJECT = "REJECT";

    public ObjectLesson {
        objectTokens = objectTokens == null ? Set.of() : Set.copyOf(objectTokens);
    }

    public boolean rejected() {
        return REJECT.equals(polarity);
    }
}
