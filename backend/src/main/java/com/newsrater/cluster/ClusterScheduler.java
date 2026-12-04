package com.newsrater.cluster;

import com.newsrater.config.FeatureFlags;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the corpus on the ingest delay. A headline is not fetched and does not call openHeadline. */
@Component
public class ClusterScheduler {

    private final FeatureFlags flags;
    private final ClusterPipeline pipeline;

    public ClusterScheduler(FeatureFlags flags, ClusterPipeline pipeline) {
        this.flags = flags;
        this.pipeline = pipeline;
    }

    @Scheduled(fixedDelayString = "${news-rater.ingest.poll-delay:60000}")
    public void poll() {
        if (!flags.isCluster()) {
            return;
        }
        pipeline.run();
    }
}
