package com.newsrater.cluster;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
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
        Set<String> headlines,
        List<ObjectLesson> lessons
) {
    public EventView(
            long eventKey,
            long coreArticleKey,
            String coreHeadline,
            Instant publishedAt,
            HeadlineFeatures core,
            Set<String> confirmedPeople,
            Set<String> confirmedOrganizations,
            Set<String> confirmedPlaces,
            Set<String> headlines) {
        this(eventKey, coreArticleKey, coreHeadline, publishedAt, core,
                confirmedPeople, confirmedOrganizations, confirmedPlaces, headlines, List.of());
    }

    public EventView {
        lessons = lessons == null ? List.of() : List.copyOf(lessons);
    }

    public EventView withLessons(List<ObjectLesson> remembered) {
        return new EventView(
                eventKey, coreArticleKey, coreHeadline, publishedAt, core,
                confirmedPeople, confirmedOrganizations, confirmedPlaces, headlines, remembered);
    }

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
