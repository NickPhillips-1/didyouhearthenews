package com.newsrater.cluster;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/** A private event scored as a candidate. Postings are the core plus confirmed tokens. */
public record EventView(
        long eventKey,
        long coreArticleKey,
        String coreHeadline,
        Instant publishedAt,
        HeadlineFeatures core,
        Set<String> confirmedPeople,
        Set<String> confirmedOrganizations,
        Set<String> confirmedPlaces,
        Set<String> headlines
) {
    public Set<String> people() {
        return union(core.people(), confirmedPeople);
    }

    public Set<String> organizations() {
        return union(core.organizations(), confirmedOrganizations);
    }

    public Set<String> places() {
        return union(core.places(), confirmedPlaces);
    }

    public Set<String> postingTokens() {
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        if (core != null) {
            tokens.addAll(core.retrievalTokens());
        }
        tokens.addAll(confirmedPeople);
        tokens.addAll(confirmedOrganizations);
        tokens.addAll(confirmedPlaces);
        return Set.copyOf(tokens);
    }

    private static Set<String> union(Set<String> left, Set<String> right) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (left != null) {
            values.addAll(left);
        }
        if (right != null) {
            values.addAll(right);
        }
        return Set.copyOf(values);
    }
}
