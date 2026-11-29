package com.newsrater.ingest;

import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.FeedItemDto;
import com.newsrater.service.StoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Turns a recent feed headline into a briefing. Story creation stays in
 * {@link StoryService}. This class does not write {@code dim_story} itself.
 */
@Component
public class FeedStoryOpener {

    private static final Logger log = LoggerFactory.getLogger(FeedStoryOpener.class);

    private final FeatureFlags flags;
    private final ApplicationArguments arguments;
    private final IngestFeedService feed;
    private final StoryService stories;
    private final Object gate = new Object();

    public FeedStoryOpener(FeatureFlags flags, ApplicationArguments arguments,
                           IngestFeedService feed, StoryService stories) {
        this.flags = flags;
        this.arguments = arguments;
        this.feed = feed;
        this.stories = stories;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(3)
    public void onReady() {
        openNew();
    }

    @Scheduled(fixedDelayString = "${news-rater.ingest.poll-delay:60000}")
    public void poll() {
        openNew();
    }

    void openNew() {
        if (!flags.isIngest() || arguments.containsOption("ingest.source")) {
            return;
        }
        synchronized (gate) {
            int opened = 0;
            for (FeedItemDto item : feed.list()) {
                try {
                    if (stories.openHeadline(item.headline(), item.url())) {
                        opened++;
                    }
                } catch (RuntimeException ex) {
                    log.warn("story.open.fail url={} error={}", item.url(), ex.toString());
                }
            }
            if (opened > 0) {
                log.info("story.open count={}", opened);
            }
        }
    }
}
