package com.newsrater.ingest;

import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls approved sources only while {@code news-rater.flags.ingest} is on. Not transactional. */
@Component
public class IngestScheduler {

    private final FeatureFlags flags;
    private final IngestPipeline pipeline;
    private final IngestPurge purge;
    private final ApplicationArguments arguments;
    private final ObjectProvider<TaskScheduler> schedulers;

    public IngestScheduler(FeatureFlags flags, IngestPipeline pipeline, IngestPurge purge,
                           ApplicationArguments arguments, ObjectProvider<TaskScheduler> schedulers) {
        this.flags = flags;
        this.pipeline = pipeline;
        this.purge = purge;
        this.arguments = arguments;
        this.schedulers = schedulers;
    }

    @Scheduled(fixedDelayString = "${news-rater.ingest.poll-delay:60000}")
    public void poll() {
        if (!flags.isIngest() || arguments.containsOption("ingest.source")) {
            return;
        }
        pipeline.recoverOutstanding();
        purge.purgeExpired();
        TaskScheduler scheduler = schedulers.getIfAvailable();
        String correlation = com.newsrater.audit.ActivityCorrelation.mint("i");
        for (String code : pipeline.dueSourceCodes()) {
            Runnable collect = () -> {
                String previous = com.newsrater.audit.ActivityCorrelation.swap(correlation);
                try {
                    pipeline.runOne(code);
                } finally {
                    com.newsrater.audit.ActivityCorrelation.restore(previous);
                }
            };
            if (scheduler == null) {
                collect.run();
            } else {
                scheduler.schedule(collect, Instant.now());
            }
        }
    }
}
