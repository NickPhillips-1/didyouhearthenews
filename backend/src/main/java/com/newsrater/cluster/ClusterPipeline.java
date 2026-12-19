package com.newsrater.cluster;

import com.newsrater.config.FeatureFlags;
import com.newsrater.ingest.IngestPageApplied;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One transaction per unlabeled headline. Does not call {@code openHeadline}.
 * Passes never overlap in this process: a trigger that arrives during a pass makes that pass go
 * once more instead of starting a second one over the same unlabeled rows.
 */
@Service
public class ClusterPipeline {

    /** The actor of every automatic decision. */
    public static final String ACTOR = "cluster";

    private static final Logger log = LoggerFactory.getLogger(ClusterPipeline.class);

    private final FeatureFlags flags;
    private final ClusterStore store;
    private final ClusterEngine engine;
    private final ClusterPublisher publisher;
    private final ClusterWatchService watch;
    private final JobRecorder jobs;
    private final ClusterPipeline self;
    private final ReentrantLock passLock = new ReentrantLock();
    private final AtomicBoolean again = new AtomicBoolean();

    public ClusterPipeline(
            FeatureFlags flags,
            ClusterStore store,
            ClusterEngine engine,
            ClusterPublisher publisher,
            ClusterWatchService watch,
            JobRecorder jobs,
            @org.springframework.context.annotation.Lazy ClusterPipeline self) {
        this.flags = flags;
        this.store = store;
        this.engine = engine;
        this.publisher = publisher;
        this.watch = watch;
        this.jobs = jobs;
        this.self = self;
    }

    /**
     * Same engine as the poll. Returns immediately while the cluster flag is off. A failed pass is
     * recorded as a failed grouping task and never reaches the collection run that committed the page.
     */
    @EventListener
    public void afterIngestCommit(IngestPageApplied applied) {
        if (!flags.isCluster()) {
            return;
        }
        log.debug("cluster.hook source={}", applied.sourceCode());
        Instant started = Instant.now();
        try {
            run();
        } catch (RuntimeException ex) {
            log.warn("cluster.hook.fail source_code={} code={}", applied.sourceCode(), JobRecorder.code(ex));
            jobs.failed(JobRecorder.GROUPING, started, ex);
        }
    }

    /** True while a pass is running in this process. */
    public boolean running() {
        return passLock.isLocked();
    }

    /** Runs a pass, or asks the pass already running to go once more. */
    public void run() {
        while (true) {
            if (!passLock.tryLock()) {
                again.set(true);
                if (passLock.isLocked()) {
                    return;
                }
                continue;
            }
            try {
                do {
                    again.set(false);
                    pass();
                } while (again.get());
            } finally {
                passLock.unlock();
            }
            if (!again.get()) {
                return;
            }
        }
    }

    private void pass() {
        String previous = com.newsrater.audit.ActivityCorrelation.swap(
                com.newsrater.audit.ActivityCorrelation.mint("c"));
        try {
            passBody();
        } finally {
            com.newsrater.audit.ActivityCorrelation.restore(previous);
        }
    }

    private void passBody() {
        long started = System.nanoTime();
        int[] counts = new int[6];
        int released = self.releaseWeakHolds();
        if (released > 0) {
            log.info("cluster.release holds={}", released);
        }
        for (ClusterStore.Incoming row : store.unlabeled()) {
            self.accept(row, counts);
        }
        for (ClusterStore.Revoked revoked : store.revoked()) {
            self.revoke(revoked);
        }
        for (Long eventKey : store.heldEvents()) {
            self.publish(eventKey);
        }
        self.copyPhotos();
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        store.insertRun(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5], elapsed);
        log.info(
                "cluster.run seen={} cacheHits={} scored={} assigned={} created={} reviewed={} ms={}",
                counts[0], counts[1], counts[2], counts[3], counts[4], counts[5], elapsed);
        try {
            watch.snapshot();
        } catch (RuntimeException ex) {
            log.warn("cluster.watch.fail code={}", JobRecorder.code(ex));
        }
    }

    /**
     * Drops a waiting article the current rule would not hold, so the same pass can open its own
     * story. An article a reviewer already answered stays waiting.
     */
    @Transactional
    public int releaseWeakHolds() {
        int released = 0;
        for (ClusterStore.PendingHold hold : store.pendingHolds()) {
            if (store.hasOpenReviewVerdict(hold.articleKey())) {
                continue;
            }
            HeadlineFeatures features = store.loadFeatures(hold.articleKey());
            EventView event = hold.eventKey() == null ? null : store.loadEvent(hold.eventKey());
            if (features == null || event == null || !stillHeld(features, event)) {
                if (store.releaseHold(hold.articleKey())) {
                    released++;
                }
            }
        }
        return released;
    }

    private boolean stillHeld(HeadlineFeatures features, EventView event) {
        Instant published = event.publishedAt() == null ? Instant.now() : event.publishedAt();
        HeadlineFeatures scored = features.vector() == null
                ? features.withVector(engine.embed(features.normalized()))
                : features;
        return engine.decide(scored, List.of(event), published).kind() == ClusterDecision.Kind.REVIEW;
    }

    @Transactional
    public void accept(ClusterStore.Incoming row, int[] counts) {
        process(row, counts);
    }

    @Transactional
    public void revoke(ClusterStore.Revoked revoked) {
        store.markState(revoked.articleKey(), "UNPUBLISHABLE", ACTOR);
        store.audit("PURGE", revoked.eventKey(), revoked.articleKey(), ACTOR, "headline revoked");
        publisher.publish(revoked.eventKey());
    }

    @Transactional
    public void publish(long eventKey) {
        publisher.publish(eventKey);
    }

    /** Fills clustered cards from feed photos already stored. Does not fetch pages. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(3)
    public void fillPhotos() {
        self.copyPhotos();
    }

    @Transactional
    public int copyPhotos() {
        int copied = store.copyClusteredPhotos();
        if (copied > 0) {
            log.info("cluster.photo copied={}", copied);
        }
        return copied;
    }

    private void process(ClusterStore.Incoming row, int[] counts) {
        // The unlabeled list is read outside this transaction. If anything labelled the headline in
        // between, inserting its features again would break uq_feature_article_version, and because the
        // commit hook runs inside the collection call, that exception used to close a collection run as
        // failed even though its page had committed. One decision per headline, whoever asks for it.
        if (store.hasMembership(row.articleKey())) {
            return;
        }
        counts[0]++;
        long started = System.nanoTime();
        if (row.headline() == null || row.headline().isBlank() || row.url() == null || row.url().isBlank()) {
            store.insertMembership(
                    row.articleKey(), null, "UNPUBLISHABLE", ClusterScores.zeros(), null, ACTOR, null, List.of());
            return;
        }
        if (store.publicUrlExists(row.url())) {
            return;
        }
        HeadlineFeatures analyzed = engine.analyze(row.headline());
        var cached = store.cachedEmbedding(analyzed.contentHash());
        float[] vector;
        if (cached.isPresent()) {
            counts[1]++;
            vector = Embedder.decode(cached.get());
        } else {
            vector = engine.embed(analyzed.normalized());
        }
        HeadlineFeatures features = analyzed.withVector(vector);
        Instant published = row.publishedAt() == null ? Instant.now() : row.publishedAt();
        store.insertFeature(row.articleKey(), features, row.publisherCode(), published);
        List<EventView> selected = engine.select(
                store.candidateEvents(features.retrievalTokens(), published.minus(Duration.ofDays(7))),
                features,
                published);
        counts[2] += selected.size();
        ClusterTrace traced = engine.trace(features, selected, published);
        long elapsed = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        switch (traced.decision().kind()) {
            case CREATE -> create(row, features, published, counts, traced, elapsed);
            case ASSIGN -> assign(row, features, traced, counts, elapsed);
            case REVIEW -> review(row, traced, counts, elapsed);
        }
    }

    private void create(
            ClusterStore.Incoming row,
            HeadlineFeatures features,
            Instant published,
            int[] counts,
            ClusterTrace traced,
            long elapsed) {
        long eventKey = store.insertEvent(row.articleKey(), row.headline(), published);
        store.insertMembership(
                row.articleKey(), eventKey, "APPROVED", ClusterScores.zeros(), null, ACTOR, null, List.of());
        store.insertTraces(row.articleKey(), eventKey, traced, elapsed);
        store.replacePostings(eventKey);
        store.audit("CREATE", eventKey, row.articleKey(), ACTOR, features.normalized());
        counts[4]++;
        publisher.publish(eventKey);
    }

    private void assign(
            ClusterStore.Incoming row,
            HeadlineFeatures features,
            ClusterTrace traced,
            int[] counts,
            long elapsed) {
        ClusterDecision decision = traced.decision();
        long eventKey = decision.eventKey();
        Long duplicateOf = decision.duplicate()
                ? store.duplicateTarget(eventKey, features.normalized(), row.articleKey())
                : null;
        store.insertMembership(
                row.articleKey(),
                eventKey,
                "APPROVED",
                decision.scores(),
                null,
                ACTOR,
                duplicateOf,
                decision.sharedEntities());
        store.insertTraces(row.articleKey(), eventKey, traced, elapsed);
        if (duplicateOf == null) {
            store.addConfirmed(eventKey, features);
            store.audit("ASSIGN", eventKey, row.articleKey(), ACTOR, features.normalized());
        } else {
            store.audit("DEDUPE", eventKey, row.articleKey(), ACTOR, "duplicate of " + duplicateOf);
        }
        store.replacePostings(eventKey);
        counts[3]++;
        publisher.publish(eventKey);
    }

    private void review(ClusterStore.Incoming row, ClusterTrace traced, int[] counts, long elapsed) {
        ClusterDecision decision = traced.decision();
        store.insertMembership(
                row.articleKey(),
                decision.eventKey(),
                "PENDING",
                decision.scores(),
                decision.veto(),
                ACTOR,
                null,
                decision.sharedEntities());
        store.insertTraces(row.articleKey(), decision.eventKey(), traced, elapsed);
        store.audit("REVIEW", decision.eventKey(), row.articleKey(), ACTOR, decision.veto());
        counts[5]++;
    }
}
