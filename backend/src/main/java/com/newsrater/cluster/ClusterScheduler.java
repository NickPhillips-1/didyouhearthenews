package com.newsrater.cluster;

import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls the corpus on the ingest delay. A headline is not fetched and does not call openHeadline.
 * A failed pass is recorded as a failed grouping task; the next poll tries again.
 */
@Component
public class ClusterScheduler {

    private static final Logger log = LoggerFactory.getLogger(ClusterScheduler.class);

    private final FeatureFlags flags;
    private final ClusterPipeline pipeline;
    private final JobRecorder jobs;

    public ClusterScheduler(FeatureFlags flags, ClusterPipeline pipeline, JobRecorder jobs) {
        this.flags = flags;
        this.pipeline = pipeline;
        this.jobs = jobs;
    }

    @Scheduled(fixedDelayString = "${news-rater.ingest.poll-delay:60000}")
    public void poll() {
        if (!flags.isCluster()) {
            return;
        }
        Instant started = Instant.now();
        try {
            pipeline.run();
        } catch (RuntimeException ex) {
            log.warn("cluster.poll.fail code={}", JobRecorder.code(ex));
            jobs.failed(JobRecorder.GROUPING, started, ex);
        }
    }
}
