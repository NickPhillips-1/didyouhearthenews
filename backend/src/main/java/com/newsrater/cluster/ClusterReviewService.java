package com.newsrater.cluster;

import com.newsrater.dto.ClusterReviewDto;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Editorial actions. The actor is the signed-in administrator. Every verdict is written to
 * {@code cluster.fact_correction} beside the grouping step's original decision.
 */
@Service
public class ClusterReviewService {

    private final ClusterStore store;
    private final ClusterEngine engine;
    private final ClusterPublisher publisher;
    private final CorrectionRecorder corrections;

    public ClusterReviewService(
            ClusterStore store, ClusterEngine engine, ClusterPublisher publisher, CorrectionRecorder corrections) {
        this.store = store;
        this.engine = engine;
        this.publisher = publisher;
        this.corrections = corrections;
    }

    @Transactional(readOnly = true)
    public List<ClusterReviewDto> queue() {
        return store.pending();
    }

    @Transactional
    public boolean approve(long membershipId, String actor) {
        return approve(membershipId, actor, ReviewContext.queue());
    }

    @Transactional
    public boolean approve(long membershipId, String actor, ReviewContext context) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        if (found.isEmpty()) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        if (membership.eventKey() == null) {
            return false;
        }
        CorrectionRecorder.Original original = corrections.original(membership.articleKey());
        if (!store.granted(membership.publisherCode())) {
            long audit = store.audit("APPROVE", membership.eventKey(), membership.articleKey(), actor,
                    "source not approved", membership.state(), membership.eventKey());
            record(context, audit, "APPROVE_ARTICLE", false, membership.articleKey(), membership.eventKey(),
                    membership.eventKey(), membership.eventKey(), null, original, membership.state(),
                    membership.state(), actor);
            return true;
        }
        store.updateMembership(
                membershipId,
                membership.eventKey(),
                "APPROVED",
                ClusterScores.zeros(),
                null,
                actor,
                membership.duplicateOf(),
                List.of());
        rememberHeld(membership, ObjectLesson.ACCEPT, context);
        long audit = store.audit("APPROVE", membership.eventKey(), membership.articleKey(), actor, null,
                membership.state(), membership.eventKey());
        record(context, audit, "APPROVE_ARTICLE", false, membership.articleKey(), membership.eventKey(),
                membership.eventKey(), membership.eventKey(), null, original, membership.state(), "APPROVED", actor);
        publisher.publish(membership.eventKey(), "APPROVE", membership.articleKey());
        return true;
    }

    /** Confirms every hold. A waiting article was vetoed, so it stays off the story. */
    @Transactional
    public int rejectAll(String actor) {
        int rejected = 0;
        for (ClusterReviewDto item : List.copyOf(store.pending())) {
            if (reject(item.membershipId(), actor)) {
                rejected++;
            }
        }
        return rejected;
    }

    @Transactional
    public boolean reject(long membershipId, String actor) {
        return reject(membershipId, actor, ReviewContext.queue());
    }

    /**
     * Leaves the article out. Removing an article the grouping step placed is a grouping correction;
     * rejecting a held article answers the question the step asked.
     */
    @Transactional
    public boolean reject(long membershipId, String actor, ReviewContext context) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        if (found.isEmpty() || found.get().eventKey() == null) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        CorrectionRecorder.Original original = corrections.original(membership.articleKey());
        boolean placed = "APPROVED".equals(membership.state());
        store.updateMembership(
                membershipId,
                membership.eventKey(),
                "REJECTED",
                ClusterScores.zeros(),
                null,
                actor,
                membership.duplicateOf(),
                List.of());
        if (!placed) {
            rememberHeld(membership, ObjectLesson.REJECT, context);
        }
        long audit = store.audit("REJECT", membership.eventKey(), membership.articleKey(), actor, null,
                membership.state(), membership.eventKey());
        record(context, audit, placed ? "REMOVE_ARTICLE" : "REJECT_ARTICLE",
                placed && ClusterPipeline.ACTOR.equals(membership.actor()),
                membership.articleKey(), membership.eventKey(), membership.eventKey(), null, null, original,
                membership.state(), "REJECTED", actor);
        publisher.publish(membership.eventKey(), "REJECT", membership.articleKey());
        return true;
    }

    /**
     * Puts a membership back to the group and state it had before an administrator's change (undo).
     * A waiting row gets its hold reason back. Both groups are published again.
     */
    @Transactional
    public boolean restore(long membershipId, long eventKey, String state, String veto, Long duplicateOf,
                           String actor) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        if (found.isEmpty() || store.loadEvent(eventKey) == null) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        Long previous = membership.eventKey();
        store.updateMembership(membershipId, eventKey, state, ClusterScores.zeros(),
                "PENDING".equals(state) ? veto : null, actor, "APPROVED".equals(state) ? duplicateOf : null, List.of());
        if ("PENDING".equals(state)) {
            store.reverseLessonsForArticle(membership.articleKey(), eventKey);
        }
        String action = switch (state) {
            case "PENDING" -> "REVIEW";
            case "REJECTED" -> "REJECT";
            default -> "REASSIGN";
        };
        store.audit(action, eventKey, membership.articleKey(), actor, "undo", membership.state(), previous);
        if ("APPROVED".equals(state)) {
            store.replacePostings(eventKey);
        }
        if (previous != null && previous != eventKey) {
            publisher.publish(previous, action, membership.articleKey());
        }
        publisher.publish(eventKey, action, membership.articleKey());
        return true;
    }

    @Transactional
    public boolean merge(long survivorEventId, long absorbedEventId, String actor) {
        return merge(survivorEventId, absorbedEventId, actor, ReviewContext.queue());
    }

    @Transactional
    public boolean merge(long survivorEventId, long absorbedEventId, String actor, ReviewContext context) {
        if (survivorEventId == absorbedEventId) {
            return false;
        }
        EventView survivor = store.loadEvent(survivorEventId);
        EventView absorbed = store.loadEvent(absorbedEventId);
        if (survivor == null || absorbed == null) {
            return false;
        }
        long core = survivor.coreArticleKey();
        CorrectionRecorder.Original original = corrections.original(absorbed.coreArticleKey());
        store.moveMemberships(absorbedEventId, survivorEventId);
        store.replacePostings(survivorEventId);
        publisher.publish(absorbedEventId, "MERGE", null);
        store.deleteEvent(absorbedEventId);
        long audit = store.audit("MERGE", survivorEventId, core, actor, "absorbed " + absorbedEventId,
                null, absorbedEventId);
        record(context, audit, "COMBINE_STORIES", true, absorbed.coreArticleKey(), survivorEventId,
                absorbedEventId, survivorEventId, absorbedEventId, original, null, null, actor);
        publisher.publish(survivorEventId, "MERGE", null);
        EventView after = store.loadEvent(survivorEventId);
        return after != null && after.coreArticleKey() == core;
    }

    @Transactional
    public boolean split(long eventId, List<Long> articleKeys, String actor) {
        return split(eventId, articleKeys, actor, ReviewContext.queue()) != null;
    }

    /** Moves the chosen articles onto a new group. Returns that group's key, or null. */
    @Transactional
    public Long split(long eventId, List<Long> articleKeys, String actor, ReviewContext context) {
        if (articleKeys == null || articleKeys.isEmpty()) {
            return null;
        }
        List<ClusterStore.MemberRef> members = store.members(eventId);
        List<ClusterStore.MemberRef> moving = members.stream()
                .filter(member -> articleKeys.contains(member.articleKey()))
                .sorted(Comparator
                        .comparing(ClusterStore.MemberRef::publishedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingLong(ClusterStore.MemberRef::articleKey))
                .toList();
        if (moving.isEmpty()) {
            return null;
        }
        ClusterStore.MemberRef core = moving.get(0);
        HeadlineFeatures features = store.loadFeatures(core.articleKey());
        if (features == null) {
            return null;
        }
        List<CorrectionRecorder.Original> originals = moving.stream()
                .map(member -> corrections.original(member.articleKey()))
                .toList();
        long created = store.insertEvent(core.articleKey(), features.headline(), core.publishedAt());
        for (ClusterStore.MemberRef member : moving) {
            store.updateMembership(
                    member.membershipKey(),
                    created,
                    member.state(),
                    ClusterScores.zeros(),
                    null,
                    actor,
                    null,
                    List.of());
        }
        store.addConfirmed(created, features);
        store.replacePostings(created);
        List<ClusterStore.MemberRef> remaining = store.members(eventId);
        if (remaining.isEmpty()) {
            publisher.publish(eventId, "SPLIT", core.articleKey());
        } else {
            EventView current = store.loadEvent(eventId);
            long currentCore = current == null ? -1 : current.coreArticleKey();
            boolean coreRemains = remaining.stream().anyMatch(member -> member.articleKey() == currentCore);
            if (!coreRemains) {
                ClusterStore.MemberRef next = remaining.stream()
                        .min(Comparator
                                .comparing(ClusterStore.MemberRef::publishedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                                .thenComparingLong(ClusterStore.MemberRef::articleKey))
                        .orElseThrow();
                HeadlineFeatures nextFeatures = store.loadFeatures(next.articleKey());
                store.retargetCore(eventId, next.articleKey(), nextFeatures.headline(), next.publishedAt());
            }
            store.replacePostings(eventId);
        }
        long audit = store.audit("SPLIT", created, core.articleKey(), actor, "from " + eventId, null, eventId);
        for (int i = 0; i < moving.size(); i++) {
            ClusterStore.MemberRef member = moving.get(i);
            record(context, audit, "SEPARATE_ARTICLES", true, member.articleKey(), eventId, eventId, created, null,
                    originals.get(i), member.state(), member.state(), actor);
        }
        publisher.publish(eventId, "SPLIT", core.articleKey());
        publisher.publish(created, "SPLIT", core.articleKey());
        return created;
    }

    @Transactional
    public boolean reassign(long membershipId, long destinationEventId, String actor) {
        return reassign(membershipId, destinationEventId, actor, ReviewContext.queue());
    }

    @Transactional
    public boolean reassign(long membershipId, long destinationEventId, String actor, ReviewContext context) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        EventView destination = store.loadEvent(destinationEventId);
        if (found.isEmpty() || destination == null) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        Long previous = membership.eventKey();
        HeadlineFeatures features = store.loadFeatures(membership.articleKey());
        if (features == null) {
            return false;
        }
        CorrectionRecorder.Original original = corrections.original(membership.articleKey());
        Instant published = destination.publishedAt() == null ? Instant.now() : destination.publishedAt();
        ClusterDecision decision = engine.decide(features, List.of(destination), published);
        boolean assign = decision.kind() == ClusterDecision.Kind.ASSIGN;
        store.updateMembership(
                membershipId,
                destinationEventId,
                assign ? "APPROVED" : "PENDING",
                decision.scores(),
                assign ? null : decision.veto(),
                actor,
                assign && decision.duplicate() ? membership.articleKey() : null,
                decision.sharedEntities());
        long audit = store.audit("REASSIGN", destinationEventId, membership.articleKey(), actor,
                assign ? "assigned" : "pending", membership.state(), previous);
        record(context, audit, "MOVE_ARTICLE", true, membership.articleKey(),
                previous == null ? destinationEventId : previous, previous, destinationEventId, null, original,
                membership.state(), assign ? "APPROVED" : "PENDING", actor);
        if (previous != null && previous != destinationEventId) {
            publisher.publish(previous, "REASSIGN", membership.articleKey());
        }
        publisher.publish(destinationEventId, "REASSIGN", membership.articleKey());
        return true;
    }

    /**
     * An administrator places the article in the group. The administrator's decision wins: the row is
     * grouped even when the engine would hold it. The engine's scores against the group stay on the row
     * as evidence. {@code kind} is ADD_ARTICLE or MOVE_ARTICLE.
     */
    @Transactional
    public boolean adminAssign(long membershipId, long destinationEventId, String actor, String kind,
                               ReviewContext context) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        EventView destination = store.loadEvent(destinationEventId);
        if (found.isEmpty() || destination == null) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        Long previous = membership.eventKey();
        if (previous != null && previous == destinationEventId && "APPROVED".equals(membership.state())) {
            return false;
        }
        HeadlineFeatures features = store.loadFeatures(membership.articleKey());
        if (features == null) {
            return false;
        }
        CorrectionRecorder.Original original = corrections.original(membership.articleKey());
        Instant published = destination.publishedAt() == null ? Instant.now() : destination.publishedAt();
        ClusterDecision decision = engine.decide(features, List.of(destination), published);
        Long duplicateOf = store.duplicateTarget(destinationEventId, features.normalized(), membership.articleKey());
        EventView previousView = previous != null && previous != destinationEventId ? store.loadEvent(previous) : null;
        boolean wasCore = previousView != null && previousView.coreArticleKey() == membership.articleKey();
        store.updateMembership(
                membershipId,
                destinationEventId,
                "APPROVED",
                decision.scores(),
                null,
                actor,
                duplicateOf,
                decision.sharedEntities());
        if (duplicateOf == null) {
            store.addConfirmed(destinationEventId, features);
        }
        store.replacePostings(destinationEventId);
        if (wasCore) {
            store.retargetCoreToEarliest(previous);
            store.replacePostings(previous);
        }
        long audit = store.audit("REASSIGN", destinationEventId, membership.articleKey(), actor, "assigned",
                membership.state(), previous);
        Long subject = "MOVE_ARTICLE".equals(kind) && previous != null ? previous : destinationEventId;
        record(context, audit, kind, true, membership.articleKey(), subject, previous, destinationEventId, null,
                original, membership.state(), "APPROVED", actor);
        if (previous != null && previous != destinationEventId) {
            publisher.publish(previous, "REASSIGN", membership.articleKey());
        }
        publisher.publish(destinationEventId, "REASSIGN", membership.articleKey());
        return true;
    }

    /** A verdict that changes nothing on the website: confirm, mark different, or not sure. */
    @Transactional
    public void verdict(String kind, Long articleKey, Long subjectEventKey, Long otherEventKey, String actor,
                        ReviewContext context) {
        CorrectionRecorder.Original original = corrections.original(articleKey);
        record(context, null, kind, false, articleKey, subjectEventKey, subjectEventKey, null, otherEventKey,
                original, null, null, actor);
    }

    private void record(
            ReviewContext context,
            Long auditKey,
            String kind,
            boolean groupingCorrection,
            Long articleKey,
            Long subjectEventKey,
            Long fromEventKey,
            Long toEventKey,
            Long otherEventKey,
            CorrectionRecorder.Original original,
            String priorState,
            String newState,
            String actor) {
        ReviewContext ctx = context == null ? ReviewContext.queue() : context;
        corrections.record(new CorrectionRecorder.Correction(
                ctx.actionKey(),
                auditKey,
                kind,
                groupingCorrection,
                true,
                ctx.answer(),
                ctx.reviewItem(),
                articleKey,
                subjectEventKey == null ? null : store.storyKey(subjectEventKey),
                subjectEventKey,
                fromEventKey,
                toEventKey,
                otherEventKey,
                original,
                priorState,
                newState,
                ctx.origin(),
                actor,
                ctx.note()));
    }

    /**
     * Writes a lesson only when this row was waiting. The in-memory state is the state before the
     * update. An approval that leaves the row waiting, because the source is not approved, writes none.
     */
    private void rememberHeld(ClusterStore.Membership membership, String polarity, ReviewContext context) {
        if (!"PENDING".equals(membership.state()) || membership.eventKey() == null) {
            return;
        }
        HeadlineFeatures features = store.loadFeatures(membership.articleKey());
        if (features == null || features.objectTokens().isEmpty()) {
            return;
        }
        store.insertLesson(
                membership.eventKey(),
                membership.articleKey(),
                polarity,
                features.lemma(),
                features.objectTokens(),
                context == null ? null : context.actionKey());
    }
}
