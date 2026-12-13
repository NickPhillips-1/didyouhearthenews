package com.newsrater.office;

import com.newsrater.config.FeatureFlags;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Refreshes official rosters while {@code news-rater.flags.office} is on. Not transactional. */
@Component
public class OfficeScheduler {

    private final FeatureFlags flags;
    private final OfficeService office;

    public OfficeScheduler(FeatureFlags flags, OfficeService office) {
        this.flags = flags;
        this.office = office;
    }

    @Scheduled(
            fixedDelayString = "${news-rater.office.poll-delay:86400000}",
            initialDelayString = "${news-rater.office.initial-delay:60000}")
    public void poll() {
        if (!flags.isOffice()) {
            return;
        }
        office.poll();
    }
}
