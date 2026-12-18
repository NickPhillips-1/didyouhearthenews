package com.newsrater.cluster;

import com.newsrater.ingest.ContentHash;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Scores a headline against a posting list. Object agreement assigns.
 * A near miss waits: the same action with a shared subject word, two shared
 * subject words, a subject overlap of {@link #HOLD_OBJECT}, a place conflict,
 * or a person as the only shared name. One shared word, such as a country
 * name, opens a new story. Cosine is not the cutoff.
 */
@Component
public class ClusterEngine {

    /** The decision rule. A change to the rule or its thresholds is a new version. */
    public static final String VERSION = "object-rule-3";

    static final Duration NEAR = Duration.ofHours(48);
    static final Duration FAR = Duration.ofDays(7);
    static final int MAX_CANDIDATES = 25;
    static final double OBJECT_AGREE = 0.8;
    /** Subject overlap that waits for review without being strong enough to assign. */
    static final double HOLD_OBJECT = 0.5;
    /** Shared subject words that wait even when the actions differ. */
    static final int HOLD_OBJECTS = 2;
    static final int CONTENT_FLOOR = 2;
    static final double MIN_TIME = 0.5;

    private final Lexicon lexicon;
    private final Embedder embedder;

    public ClusterEngine(Lexicon lexicon, Embedder embedder) {
        this.lexicon = lexicon;
        this.embedder = embedder;
    }

    public HeadlineFeatures analyze(String headline) {
        String normalized = lexicon.normalize(headline);
        List<String> tokens = lexicon.tokens(normalized);
        boolean[] marks = new boolean[tokens.size()];
        Set<String> people = Lexicon.setOf(lexicon.matchPeople(tokens, marks));
        Set<String> places = Lexicon.setOf(lexicon.matchPlaces(tokens, marks));
        Set<String> organizations = Lexicon.setOf(lexicon.matchInstitutions(tokens, marks));
        boolean[] objectMarks = marks.clone();
        String lemma = lexicon.lemma(tokens, objectMarks);
        LinkedHashSet<String> objectTokens = new LinkedHashSet<>();
        LinkedHashSet<String> contentTokens = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (isNumber(token)) {
                continue;
            }
            if (!Lexicon.STOP.contains(token)) {
                contentTokens.add(token);
            }
            if (!objectMarks[i] && !Lexicon.STOP.contains(token) && !Lexicon.TITLES.contains(token)) {
                objectTokens.add(token);
            }
        }
        return new HeadlineFeatures(
                headline,
                normalized,
                ContentHash.sha256(normalized),
                null,
                lemma,
                Set.copyOf(objectTokens),
                Set.copyOf(contentTokens),
                people,
                organizations,
                places);
    }

    public float[] embed(String normalized) {
        return embedder.embed(normalized);
    }

    public List<EventView> select(List<EventView> events, HeadlineFeatures incoming, Instant publishedAt) {
        List<EventView> matched = new ArrayList<>();
        if (events == null || incoming == null) {
            return matched;
        }
        for (EventView event : events) {
            if (event == null || event.core() == null) {
                continue;
            }
            if (!sharesPosting(event, incoming)) {
                continue;
            }
            if (!inWindow(event, incoming, publishedAt)) {
                continue;
            }
            matched.add(event);
        }
        matched.sort(Comparator
                .comparingInt((EventView event) -> sharedCount(incoming.objectTokens(), event.core().objectTokens()))
                .reversed()
                .thenComparing(Comparator.comparingInt((EventView event) ->
                        sharedCount(incoming.contentTokens(), event.core().contentTokens())).reversed())
                .thenComparing(EventView::publishedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        if (matched.size() > MAX_CANDIDATES) {
            return List.copyOf(matched.subList(0, MAX_CANDIDATES));
        }
        return List.copyOf(matched);
    }

    public ClusterDecision decide(HeadlineFeatures incoming, List<EventView> candidates, Instant publishedAt) {
        return trace(incoming, candidates, publishedAt).decision();
    }

    /** Same loop as {@link #decide}. The candidate list is what that loop already scored. */
    public ClusterTrace trace(HeadlineFeatures incoming, List<EventView> candidates, Instant publishedAt) {
        String objectText = String.join(" ", incoming.objectTokens());
        if (candidates == null || candidates.isEmpty()) {
            return new ClusterTrace(new ClusterDecision(
                    ClusterDecision.Kind.CREATE, null, null, ClusterScores.zeros(), false, List.of(), objectText),
                    List.of());
        }
        List<Scored> scored = new ArrayList<>();
        Scored bestAssign = null;
        Scored bestHold = null;
        for (EventView candidate : candidates) {
            Scored row = score(incoming, candidate, publishedAt);
            scored.add(row);
            if (row.assign && (bestAssign == null || better(row, bestAssign))) {
                bestAssign = row;
            }
            if (row.hold && (bestHold == null || better(row, bestHold))) {
                bestHold = row;
            }
        }
        ClusterDecision decision;
        Long chosen = null;
        if (bestAssign != null) {
            decision = bestAssign.toDecision(ClusterDecision.Kind.ASSIGN, objectText);
            chosen = bestAssign.eventKey();
        } else if (bestHold != null) {
            decision = bestHold.toDecision(ClusterDecision.Kind.REVIEW, objectText);
            chosen = bestHold.eventKey();
        } else {
            decision = new ClusterDecision(
                    ClusterDecision.Kind.CREATE, null, null, ClusterScores.zeros(), false, List.of(), objectText);
        }
        List<ClusterCandidate> rows = new ArrayList<>();
        int rank = 1;
        for (Scored row : scored) {
            boolean isChosen = chosen != null && chosen == row.eventKey();
            rows.add(row.toCandidate(rank++, isChosen));
        }
        return new ClusterTrace(decision, List.copyOf(rows));
    }

    private Scored score(HeadlineFeatures incoming, EventView event, Instant publishedAt) {
        HeadlineFeatures core = event.core();
        boolean identical = incoming.normalized().equals(core.normalized());
        double objectScore = jaccard(incoming.objectTokens(), core.objectTokens());
        boolean objectAgrees = identical
                || (!incoming.objectTokens().isEmpty() && objectScore >= OBJECT_AGREE);
        double cosine = Embedder.cosine(incoming.vector(), core.vector());
        Set<String> sharedPeople = intersect(incoming.people(), event.people());
        Set<String> sharedOrgs = intersect(incoming.organizations(), event.organizations());
        Set<String> sharedPlaces = sharedPlaces(incoming.places(), event.places());
        double entityScore = jaccard(entities(incoming), entities(event));
        double timeScore = time(event.publishedAt(), publishedAt);
        double lemmaScore = lemmaScore(incoming.lemma(), core.lemma());
        boolean placeOk = lexicon.samePlace(incoming.places(), event.places());
        double placeScore = placeOk ? 1 : 0;
        boolean personOnly = !sharedPeople.isEmpty()
                && sharedOrgs.isEmpty()
                && sharedPlaces.isEmpty()
                && intersect(incoming.objectTokens(), core.objectTokens()).isEmpty()
                && !identical;
        LessonMatch remembered = lessons(incoming, event);
        if (remembered.accepted()) {
            objectAgrees = true;
        }
        boolean lemmaOk = identical
                || (lemmaScore == 1 && (incoming.lemma() != null || core.lemma() != null))
                || (objectScore == 1 && !incoming.objectTokens().isEmpty())
                || remembered.lemmaOk();
        boolean assign = !remembered.rejected()
                && (identical || (objectAgrees && lemmaOk))
                && placeOk
                && !personOnly
                && timeScore >= MIN_TIME;
        int sharedObjects = sharedCount(incoming.objectTokens(), core.objectTokens());
        int contentOverlap = sharedCount(incoming.contentTokens(), core.contentTokens());
        boolean sameLemma = incoming.lemma() != null && incoming.lemma().equals(core.lemma());
        boolean hold = !remembered.rejected() && (
                personOnly
                || (!placeOk && sharedObjects > 0)
                || sharedObjects >= HOLD_OBJECTS
                || (!incoming.objectTokens().isEmpty() && objectScore >= HOLD_OBJECT)
                || (sameLemma && (sharedObjects > 0 || contentOverlap >= CONTENT_FLOOR)));
        String veto = null;
        if (!assign) {
            if (!placeOk) {
                veto = ClusterDecision.PLACE;
            } else if (personOnly) {
                veto = ClusterDecision.PERSON;
            } else if (remembered.rejected() || !objectAgrees) {
                veto = ClusterDecision.DIFFERENT_OBJECT;
            } else if (!lemmaOk) {
                veto = ClusterDecision.ACTION;
            }
        }
        List<String> shared = new ArrayList<>();
        shared.addAll(sharedPeople);
        shared.addAll(sharedOrgs);
        shared.addAll(sharedPlaces);
        boolean duplicate = identical && event.headlines() != null && event.headlines().contains(incoming.normalized());
        ClusterScores scores = new ClusterScores(objectScore, cosine, entityScore, timeScore, lemmaScore, placeScore);
        return new Scored(
                event.eventKey(), veto, scores, duplicate, List.copyOf(shared),
                assign, hold || identical, contentOverlap, identical);
    }

    private boolean inWindow(EventView event, HeadlineFeatures incoming, Instant publishedAt) {
        if (event.publishedAt() == null || publishedAt == null) {
            return true;
        }
        Duration age = Duration.between(event.publishedAt(), publishedAt).abs();
        if (age.compareTo(NEAR) <= 0) {
            return true;
        }
        if (age.compareTo(FAR) <= 0) {
            return sharesObject(incoming, event.core())
                    || (incoming.lemma() != null && incoming.lemma().equals(event.core().lemma()));
        }
        return false;
    }

    private static boolean sharesPosting(EventView event, HeadlineFeatures incoming) {
        Set<String> posted = event.postingTokens();
        for (String token : incoming.retrievalTokens()) {
            if (posted.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sharesObject(HeadlineFeatures incoming, HeadlineFeatures core) {
        return !intersect(incoming.objectTokens(), core.objectTokens()).isEmpty();
    }

    /**
     * An accepted subject uses the same object bar as the core. An exact object match, or the same
     * action, can assign. A rejected subject is not assigned and is not held on this story.
     * A reject wins when the headline agrees with both.
     */
    private static LessonMatch lessons(HeadlineFeatures incoming, EventView event) {
        if (incoming.objectTokens().isEmpty() || event.lessons() == null || event.lessons().isEmpty()) {
            return LessonMatch.NONE;
        }
        boolean accepted = false;
        boolean lemmaOk = false;
        boolean rejected = false;
        for (ObjectLesson lesson : event.lessons()) {
            if (lesson.objectTokens().isEmpty()) {
                continue;
            }
            double score = jaccard(incoming.objectTokens(), lesson.objectTokens());
            if (score < OBJECT_AGREE) {
                continue;
            }
            if (lesson.rejected()) {
                rejected = true;
                continue;
            }
            accepted = true;
            if (score == 1.0 || (lesson.lemma() != null && lesson.lemma().equals(incoming.lemma()))) {
                lemmaOk = true;
            }
        }
        return new LessonMatch(accepted && !rejected, lemmaOk && !rejected, rejected);
    }

    private record LessonMatch(boolean accepted, boolean lemmaOk, boolean rejected) {
        private static final LessonMatch NONE = new LessonMatch(false, false, false);
    }

    private Set<String> sharedPlaces(Set<String> left, Set<String> right) {
        LinkedHashSet<String> shared = new LinkedHashSet<>();
        for (String place : left) {
            for (String other : right) {
                if (lexicon.contains(place, other) || lexicon.contains(other, place)) {
                    shared.add(place);
                    shared.add(other);
                }
            }
        }
        return shared;
    }

    private static Set<String> entities(HeadlineFeatures features) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.addAll(features.people());
        values.addAll(features.organizations());
        values.addAll(features.places());
        return values;
    }

    private static Set<String> entities(EventView event) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.addAll(event.people());
        values.addAll(event.organizations());
        values.addAll(event.places());
        return values;
    }

    private static double lemmaScore(String left, String right) {
        if (left == null || right == null) {
            return left == null && right == null ? 1 : 0.5;
        }
        return left.equals(right) ? 1 : 0;
    }

    private static double time(Instant core, Instant incoming) {
        if (core == null || incoming == null) {
            return 1;
        }
        Duration age = Duration.between(core, incoming).abs();
        if (age.compareTo(NEAR) <= 0) {
            return 1;
        }
        if (age.compareTo(FAR) <= 0) {
            return 0.5;
        }
        return 0;
    }

    static double jaccard(Set<String> left, Set<String> right) {
        if (left.isEmpty() && right.isEmpty()) {
            return 1;
        }
        int shared = sharedCount(left, right);
        int union = left.size() + right.size() - shared;
        if (union == 0) {
            return 0;
        }
        return (double) shared / union;
    }

    private static boolean isNumber(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static int sharedCount(Set<String> left, Set<String> right) {
        int shared = 0;
        for (String token : left) {
            if (right.contains(token)) {
                shared++;
            }
        }
        return shared;
    }

    private static Set<String> intersect(Set<String> left, Set<String> right) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String token : left) {
            if (right.contains(token)) {
                values.add(token);
            }
        }
        return values;
    }

    private static boolean better(Scored left, Scored right) {
        int object = Double.compare(left.scores.objectScore(), right.scores.objectScore());
        if (object != 0) {
            return object > 0;
        }
        return Double.compare(left.scores.cosine(), right.scores.cosine()) > 0;
    }

    private record Scored(
            long eventKey,
            String veto,
            ClusterScores scores,
            boolean duplicate,
            List<String> shared,
            boolean assign,
            boolean hold,
            int contentOverlap,
            boolean identical
    ) {
        private ClusterDecision toDecision(ClusterDecision.Kind kind, String objectText) {
            return new ClusterDecision(kind, eventKey, veto, scores, duplicate, shared, objectText);
        }

        private ClusterCandidate toCandidate(int rank, boolean chosen) {
            return new ClusterCandidate(
                    eventKey, rank, chosen, scores, contentOverlap, identical, assign, hold, veto, duplicate);
        }
    }
}
