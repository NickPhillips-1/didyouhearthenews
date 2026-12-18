package com.newsrater.cluster;

import com.newsrater.dto.ClusterReviewDto;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Editorial actions. The actor is the signed-in administrator. */
@Service
public class ClusterReviewService {

    private final ClusterStore store;
    private final ClusterEngine engine;
    private final ClusterPublisher publisher;

    public ClusterReviewService(ClusterStore store, ClusterEngine engine, ClusterPublisher publisher) {
        this.store = store;
        this.engine = engine;
        this.publisher = publisher;
    }

    @Transactional(readOnly = true)
    public List<ClusterReviewDto> queue() {
        return store.pending();
    }

    @Transactional
    public boolean approve(long membershipId, String actor) {
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        if (found.isEmpty()) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        if (membership.eventKey() == null) {
            return false;
        }
        if (!store.granted(membership.publisherCode())) {
            store.audit("APPROVE", membership.eventKey(), membership.articleKey(), actor, "source not approved");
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
        store.audit("APPROVE", membership.eventKey(), membership.articleKey(), actor, null);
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
        Optional<ClusterStore.Membership> found = store.membership(membershipId);
        if (found.isEmpty() || found.get().eventKey() == null) {
            return false;
        }
        ClusterStore.Membership membership = found.get();
        store.updateMembership(
                membershipId,
                membership.eventKey(),
                "REJECTED",
                ClusterScores.zeros(),
                null,
                actor,
                membership.duplicateOf(),
                List.of());
        store.audit("REJECT", membership.eventKey(), membership.articleKey(), actor, null);
        publisher.publish(membership.eventKey(), "REJECT", membership.articleKey());
        return true;
    }

    @Transactional
    public boolean merge(long survivorEventId, long absorbedEventId, String actor) {
        if (survivorEventId == absorbedEventId) {
            return false;
        }
        EventView survivor = store.loadEvent(survivorEventId);
        EventView absorbed = store.loadEvent(absorbedEventId);
        if (survivor == null || absorbed == null) {
            return false;
        }
        long core = survivor.coreArticleKey();
        store.moveMemberships(absorbedEventId, survivorEventId);
        store.replacePostings(survivorEventId);
        publisher.publish(absorbedEventId, "MERGE", null);
        store.deleteEvent(absorbedEventId);
        store.audit("MERGE", survivorEventId, core, actor, "absorbed " + absorbedEventId);
        publisher.publish(survivorEventId, "MERGE", null);
        EventView after = store.loadEvent(survivorEventId);
        return after != null && after.coreArticleKey() == core;
    }

    @Transactional
    public boolean split(long eventId, List<Long> articleKeys, String actor) {
        if (articleKeys == null || articleKeys.isEmpty()) {
            return false;
        }
        List<ClusterStore.MemberRef> members = store.members(eventId);
        List<ClusterStore.MemberRef> moving = members.stream()
                .filter(member -> articleKeys.contains(member.articleKey()))
                .sorted(Comparator
                        .comparing(ClusterStore.MemberRef::publishedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingLong(ClusterStore.MemberRef::articleKey))
                .toList();
        if (moving.isEmpty()) {
            return false;
        }
        ClusterStore.MemberRef core = moving.get(0);
        HeadlineFeatures features = store.loadFeatures(core.articleKey());
        if (features == null) {
            return false;
        }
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
        store.audit("SPLIT", created, core.articleKey(), actor, "from " + eventId);
        publisher.publish(eventId, "SPLIT", core.articleKey());
        publisher.publish(created, "SPLIT", core.articleKey());
        return true;
    }

    @Transactional
    public boolean reassign(long membershipId, long destinationEventId, String actor) {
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
        store.audit("REASSIGN", destinationEventId, membership.articleKey(), actor,
                assign ? "assigned" : "pending");
        if (previous != null && previous != destinationEventId) {
            publisher.publish(previous, "REASSIGN", membership.articleKey());
        }
        publisher.publish(destinationEventId, "REASSIGN", membership.articleKey());
        return true;
    }
}
