package com.newsrater.cluster;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One headline after case-folding, entity marks, and the optional cached vector. */
public record HeadlineFeatures(
        String headline,
        String normalized,
        String contentHash,
        float[] vector,
        String lemma,
        Set<String> objectTokens,
        Set<String> contentTokens,
        Set<String> people,
        Set<String> organizations,
        Set<String> places
) {
    public HeadlineFeatures withVector(float[] vector) {
        return new HeadlineFeatures(
                headline, normalized, contentHash, vector, lemma,
                objectTokens, contentTokens, people, organizations, places);
    }

    public Set<String> retrievalTokens() {
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        tokens.addAll(objectTokens);
        tokens.addAll(contentTokens);
        tokens.addAll(people);
        tokens.addAll(organizations);
        tokens.addAll(places);
        if (lemma != null && !lemma.isBlank()) {
            tokens.add(lemma);
        }
        return Set.copyOf(tokens);
    }
}
