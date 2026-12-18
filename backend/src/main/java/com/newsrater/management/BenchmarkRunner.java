package com.newsrater.management;

import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Scores one algorithm version on the frozen benchmark, so two versions can be compared on the same
 * reviewed pairs. For each pair it replays the decision the step would make for the later article
 * against a one-article story built from the earlier one, and stores that prediction.
 *
 * <p>This is a replay against stored headline features. It never writes a membership, an audit row, or
 * a story, so it cannot change what readers see or how anything is grouped. It runs once per version,
 * in its own transaction, and records itself as a task.
 */
@Component
public class BenchmarkRunner {

    private static final Logger log = LoggerFactory.getLogger(BenchmarkRunner.class);

    private final EvaluationStore store;
    private final PairReplay replay;
    private final AlgorithmVersionRegistry versions;
    private final FeatureFlags flags;
    private final JobRecorder jobs;
    private final TransactionTemplate transactions;

    public BenchmarkRunner(
            EvaluationStore store,
            PairReplay replay,
            AlgorithmVersionRegistry versions,
            FeatureFlags flags,
            JobRecorder jobs,
            PlatformTransactionManager transactionManager) {
        this.store = store;
        this.replay = replay;
        this.versions = versions;
        this.flags = flags;
        this.jobs = jobs;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(7)
    public void onStartup() {
        if (!flags.isMonitoring()) {
            return;
        }
        Instant started = Instant.now();
        try {
            Integer scored = transactions.execute(tx -> replayIfNeeded());
            if (scored != null && scored > 0) {
                log.info("benchmark.scored version={} pairs={}", versions.currentId(), scored);
            }
            jobs.succeeded(JobRecorder.BENCHMARK, started, scored == null ? 0 : scored);
        } catch (RuntimeException ex) {
            log.warn("monitor.job.fail job=BENCHMARK code={}", JobRecorder.code(ex));
            jobs.failed(JobRecorder.BENCHMARK, started, ex);
        }
    }

    /** Scores the current version when it has no results yet. Returns the pairs scored. */
    int replayIfNeeded() {
        String versionId = versions.currentId();
        List<EvaluationStore.Pair> pairs = store.benchmarkPairs();
        if (pairs.isEmpty() || store.benchmarkResultCount(versionId) >= pairs.size()) {
            return 0;
        }
        return replay(versionId, pairs);
    }

    /** Replays every benchmark pair under one version id and stores the predictions. */
    int replay(String versionId, List<EvaluationStore.Pair> pairs) {
        Instant now = Instant.now();
        int scored = 0;
        for (EvaluationStore.Pair pair : pairs) {
            PairReplay.Result result = replay.replay(pair.leftArticleKey(), pair.rightArticleKey());
            if (result == null) {
                continue;
            }
            store.saveBenchmarkResult(
                    versionId, pair.pairKey(), result.same(), result.objectScore(), result.cosine(), now);
            scored++;
        }
        return scored;
    }
}
