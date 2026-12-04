package com.newsrater.ingest;

import com.newsrater.service.StoryService;
import java.util.Objects;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Ingest headlines stay in the corpus. They are not fetched and do not become
 * briefings. Paste-a-story still goes through {@link StoryService#create}.
 */
@Component
public class FeedStoryOpener {

    public FeedStoryOpener(StoryService stories) {
        // The briefing service is required and is not called. A test passes a
        // recorder and shows openHeadline stays unused.
        Objects.requireNonNull(stories);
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

    /**
     * Does not call {@link StoryService#openHeadline}. A new headline is not
     * fetched and does not become a briefing.
     */
    void openNew() {
    }
}
