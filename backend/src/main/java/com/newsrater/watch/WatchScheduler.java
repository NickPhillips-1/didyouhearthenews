package com.newsrater.watch;

import com.newsrater.config.FeatureFlags;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the series feeds while {@code news-rater.flags.watch} is on. Not transactional. */
@Component
public class WatchScheduler {

    private final FeatureFlags flags;
    private final WatchService watch;

    public WatchScheduler(FeatureFlags flags, WatchService watch) {
        this.flags = flags;
        this.watch = watch;
    }

    @Scheduled(
            fixedDelayString = "${news-rater.watch.poll-delay:900000}",
            initialDelayString = "${news-rater.watch.initial-delay:20000}")
    public void poll() {
        if (!flags.isWatch()) {
            return;
        }
        watch.poll();
    }
}
