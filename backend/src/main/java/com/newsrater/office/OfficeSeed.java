package com.newsrater.office;

import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Fills an empty roster from the checked-in list so the page is not blank before a poll. */
@Component
public class OfficeSeed {

    private static final Logger log = LoggerFactory.getLogger(OfficeSeed.class);

    private final FeatureFlags flags;
    private final OfficeStore store;

    public OfficeSeed(FeatureFlags flags, OfficeStore store) {
        this.flags = flags;
        this.store = store;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!flags.isOfficeSeed()) {
            return;
        }
        try {
            int inserted = store.seedIfEmpty(OfficeCatalog.seed(), Instant.now());
            log.info("office.seed inserted {}", inserted);
        } catch (RuntimeException e) {
            log.warn("office.seed failed", e);
        }
    }
}
