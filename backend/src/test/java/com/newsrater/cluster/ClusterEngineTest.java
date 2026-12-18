package com.newsrater.cluster;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClusterEngineTest {

    private final ClusterEngine engine = new ClusterEngine(new Lexicon(), new Embedder());

    @Test
    void passesAndApprovesShareALemmaAndTitleCaseMatches() {
        HeadlineFeatures lower = engine.analyze("Senate passes the aviation safety bill");
        HeadlineFeatures title = engine.analyze("Senate Passes The Aviation Safety Bill");
        HeadlineFeatures approves = engine.analyze("Senate approves the aviation safety bill");
        assertThat(lower.normalized()).isEqualTo(title.normalized());
        assertThat(lower.lemma()).isEqualTo("pass");
        assertThat(approves.lemma()).isEqualTo("pass");
        assertThat(lower.objectTokens()).isEqualTo(approves.objectTokens());
    }

    @Test
    void tokyoIsInsideJapanAndTexasConflictsWithOhio() {
        Lexicon lexicon = new Lexicon();
        assertThat(lexicon.samePlace(Set.of("tokyo"), Set.of("japan"))).isTrue();
        assertThat(lexicon.samePlace(Set.of("texas"), Set.of("ohio"))).isFalse();
    }

    @Test
    void billTemplateCosineBeatsARateParaphrase() {
        Embedder embedder = new Embedder();
        double bills = Embedder.cosine(
                embedder.embed("senate passes an aviation bill"),
                embedder.embed("senate passes a social media bill"));
        double paraphrase = Embedder.cosine(
                embedder.embed("fed raises interest rates"),
                embedder.embed("central bank lifts borrowing costs"));
        assertThat(bills).isGreaterThan(paraphrase);
        assertThat(embedder.embed("senate passes an aviation bill")).hasSize(Embedder.DIMENSIONS);
    }

    @Test
    void objectMatchStaysACandidateForSevenDaysAndAPersonDoesNot() {
        Instant start = Instant.parse("2026-03-01T00:00:00Z");
        HeadlineFeatures core = withVector(engine.analyze("Senate passes the aviation safety bill"));
        EventView event = new EventView(1, 10, core.headline(), start, core, Set.of(), Set.of(), Set.of(), Set.of(core.normalized()));
        HeadlineFeatures later = withVector(engine.analyze("Senate approves the aviation safety bill"));
        assertThat(engine.select(List.of(event), later, start.plus(DurationDays(5)))).hasSize(1);
        HeadlineFeatures person = withVector(engine.analyze("Elena Kagan speaks at a law school"));
        EventView personEvent = new EventView(
                2, 11, person.headline(), start, person, Set.of(), Set.of(), Set.of(), Set.of(person.normalized()));
        HeadlineFeatures other = withVector(engine.analyze("Elena Kagan questions the defense lawyer"));
        assertThat(engine.select(List.of(personEvent), other, start.plus(DurationDays(5)))).isEmpty();
        assertThat(engine.select(List.of(event), later, start.plus(DurationDays(8)))).isEmpty();
    }

    @Test
    void scoringStopsAtTwentyFiveAndKeepsTheBestObject() {
        Instant now = Instant.parse("2026-03-02T00:00:00Z");
        List<EventView> events = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            HeadlineFeatures features = withVector(engine.analyze("Marker note " + i + " stays local"));
            events.add(new EventView(i + 1, i + 1, features.headline(), now, features, Set.of(), Set.of(), Set.of(), Set.of(features.normalized())));
        }
        HeadlineFeatures best = withVector(engine.analyze("Senate passes the aviation safety bill marker"));
        events.add(new EventView(99, 99, best.headline(), now.minusSeconds(60), best, Set.of(), Set.of(), Set.of(), Set.of(best.normalized())));
        HeadlineFeatures incoming = withVector(engine.analyze("Senate approves the aviation safety bill marker"));
        List<EventView> selected = engine.select(events, incoming, now);
        assertThat(selected).hasSize(ClusterEngine.MAX_CANDIDATES);
        assertThat(selected).anyMatch(event -> event.eventKey() == 99);
    }

    @Test
    void traceMatchesDecideAndKeepsAtMostTwentyFiveCandidates() {
        Instant now = Instant.parse("2026-03-02T00:00:00Z");
        List<EventView> events = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            HeadlineFeatures features = withVector(engine.analyze("Marker note " + i + " stays local"));
            events.add(new EventView(
                    i + 1, i + 1, features.headline(), now, features, Set.of(), Set.of(), Set.of(), Set.of(features.normalized())));
        }
        HeadlineFeatures best = withVector(engine.analyze("Senate passes the aviation safety bill marker"));
        events.add(new EventView(99, 99, best.headline(), now.minusSeconds(60), best, Set.of(), Set.of(), Set.of(), Set.of(best.normalized())));
        HeadlineFeatures incoming = withVector(engine.analyze("Senate approves the aviation safety bill marker"));
        List<EventView> selected = engine.select(events, incoming, now);
        ClusterDecision decision = engine.decide(incoming, selected, now);
        ClusterTrace trace = engine.trace(incoming, selected, now);
        assertThat(trace.decision()).isEqualTo(decision);
        assertThat(trace.candidates()).hasSize(selected.size());
        assertThat(trace.candidates().size()).isLessThanOrEqualTo(ClusterEngine.MAX_CANDIDATES);
    }

    @Test
    void aRememberedSubjectAssignsAndARejectedSubjectDoesNotWait() {
        Instant now = Instant.parse("2026-03-02T12:00:00Z");
        HeadlineFeatures core = withVector(engine.analyze("Senate passes the aviation safety bill"));
        HeadlineFeatures accepted = withVector(engine.analyze("Senate passes the social media bill"));
        HeadlineFeatures later = withVector(engine.analyze("Senate approves the social media bill"));
        EventView event = view(core, now);

        assertThat(engine.decide(later, List.of(event), now).kind()).isEqualTo(ClusterDecision.Kind.REVIEW);

        EventView learned = event.withLessons(List.of(
                new ObjectLesson(ObjectLesson.ACCEPT, accepted.lemma(), accepted.objectTokens())));
        assertThat(engine.decide(later, List.of(learned), now).kind()).isEqualTo(ClusterDecision.Kind.ASSIGN);

        EventView blocked = event.withLessons(List.of(
                new ObjectLesson(ObjectLesson.REJECT, accepted.lemma(), accepted.objectTokens())));
        assertThat(engine.decide(later, List.of(blocked), now).kind()).isEqualTo(ClusterDecision.Kind.CREATE);
    }

    @Test
    void aPlaceConflictStillWaitsAfterAnAcceptedSubject() {
        Instant now = Instant.parse("2026-03-02T12:00:00Z");
        HeadlineFeatures texas = withVector(engine.analyze("Senate passes the aviation safety bill in Texas"));
        HeadlineFeatures ohio = withVector(engine.analyze("Senate approves the social media bill in Ohio"));
        EventView event = view(texas, now).withLessons(List.of(
                new ObjectLesson(ObjectLesson.ACCEPT, ohio.lemma(), ohio.objectTokens())));

        ClusterDecision decision = engine.decide(ohio, List.of(event), now);
        assertThat(decision.kind()).isEqualTo(ClusterDecision.Kind.REVIEW);
        assertThat(decision.veto()).isEqualTo(ClusterDecision.PLACE);
    }

    @Test
    void oneSharedWordOpensANewStoryAndTheSameActionStillWaits() {
        Instant now = Instant.parse("2026-03-02T12:00:00Z");
        HeadlineFeatures nvidia = withVector(engine.analyze(
                "The Nvidia scandal and AI are disrupting Trump's detente with China"));
        HeadlineFeatures vance = withVector(engine.analyze(
                "Vance accuses Rand Paul of doing the bidding of communist China"));
        assertThat(engine.decide(vance, List.of(view(nvidia, now)), now).kind())
                .isEqualTo(ClusterDecision.Kind.CREATE);

        HeadlineFeatures aviation = withVector(engine.analyze("Senate passes the aviation safety bill"));
        HeadlineFeatures social = withVector(engine.analyze("Senate passes a social media bill"));
        assertThat(engine.decide(social, List.of(view(aviation, now)), now).kind())
                .isEqualTo(ClusterDecision.Kind.REVIEW);
    }

    private EventView view(HeadlineFeatures features, Instant at) {
        return new EventView(
                1, 10, features.headline(), at, features, Set.of(), Set.of(), Set.of(), Set.of(features.normalized()));
    }

    private HeadlineFeatures withVector(HeadlineFeatures features) {
        return features.withVector(engine.embed(features.normalized()));
    }

    private static java.time.Duration DurationDays(int days) {
        return java.time.Duration.ofDays(days);
    }
}
