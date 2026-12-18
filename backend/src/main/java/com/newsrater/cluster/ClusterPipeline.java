package com.newsrater.cluster;

import com.newsrater.config.FeatureFlags;
import com.newsrater.ingest.IngestPageApplied;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One transaction per unlabeled headline. Does not call {@code openHeadline}. */
@Service
public class ClusterPipeline {

    private static final Logger log = LoggerFactory.getLogger(ClusterPipeline.class);

    private final FeatureFlags flags;
    private final ClusterStore store;
    private final ClusterEngine engine;
    private final ClusterPublisher publisher;
    private final ClusterWatchService watch;
    private final ClusterPipeline self;

    public ClusterPipeline(
            FeatureFlags flags,
            ClusterStore store,
            ClusterEngine engine,
            ClusterPublisher publisher,
            ClusterWatchService watch,
            @org.springframework.context.annotation.Lazy ClusterPipeline self) {
        this.flags = flags;
        this.store = store;
        this.engine = engine;
        this.publisher = publisher;
        this.watch = watch;
        this.self = self;
    }

    /** Same engine as the poll. Returns immediately while the cluster flag is off. */
    @EventListener
    public void afterIngestCommit(IngestPageApplied applied) {
        if (!flags.isCluster()) {
            return;
        }
        log.debug("cluster.hook source={}", applied.sourceCode());
        run();
    }

    public void run() {
        long started = System.nanoTime();
        int[] counts = new int[6];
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
        watch.snapshot();
    }

    @Transactional
    public void accept(ClusterStore.Incoming row, int[] counts) {
        process(row, counts);
    }

    @Transactional
    public void revoke(ClusterStore.Revoked revoked) {
        store.markState(revoked.articleKey(), "UNPUBLISHABLE", "cluster");
        store.audit("PURGE", revoked.eventKey(), revoked.articleKey(), "cluster", "headline revoked");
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
        counts[0]++;
        long started = System.nanoTime();
        if (row.headline() == null || row.headline().isBlank() || row.url() == null || row.url().isBlank()) {
            store.insertMembership(
                    row.articleKey(), null, "UNPUBLISHABLE", ClusterScores.zeros(), null, "cluster", null, List.of());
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
                row.articleKey(), eventKey, "APPROVED", ClusterScores.zeros(), null, "cluster", null, List.of());
        store.insertTraces(row.articleKey(), eventKey, traced, elapsed);
        store.replacePostings(eventKey);
        store.audit("CREATE", eventKey, row.articleKey(), "cluster", features.normalized());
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
                "cluster",
                duplicateOf,
                decision.sharedEntities());
        store.insertTraces(row.articleKey(), eventKey, traced, elapsed);
        if (duplicateOf == null) {
            store.addConfirmed(eventKey, features);
            store.audit("ASSIGN", eventKey, row.articleKey(), "cluster", features.normalized());
        } else {
            store.audit("DEDUPE", eventKey, row.articleKey(), "cluster", "duplicate of " + duplicateOf);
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
                "cluster",
                null,
                decision.sharedEntities());
        store.insertTraces(row.articleKey(), decision.eventKey(), traced, elapsed);
        store.audit("REVIEW", decision.eventKey(), row.articleKey(), "cluster", decision.veto());
        counts[5]++;
    }
}
