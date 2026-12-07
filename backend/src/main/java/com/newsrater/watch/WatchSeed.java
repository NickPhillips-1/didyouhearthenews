package com.newsrater.watch;

import com.newsrater.config.FeatureFlags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Fills an empty series from the checked-in shelf so the front page is not blank before a poll. */
@Component
public class WatchSeed {

    private static final Logger log = LoggerFactory.getLogger(WatchSeed.class);

    private final FeatureFlags flags;
    private final WatchStore store;

    public WatchSeed(FeatureFlags flags, WatchStore store) {
        this.flags = flags;
        this.store = store;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!flags.isWatchSeed()) {
            return;
        }
        try {
            int inserted = store.seedMissing(WatchCatalog.readSeed());
            log.info("watch.seed inserted {}", inserted);
        } catch (RuntimeException e) {
            log.warn("watch.seed failed", e);
        }
    }
}
