package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.CreateStoryRequest;
import com.newsrater.dto.StoryDto;
import com.newsrater.service.StoryService;
import org.junit.jupiter.api.Test;

class FeedStoryOpenerTest {

    @Test
    void doesNotCallOpenHeadline() {
        RecordingStories stories = new RecordingStories();
        FeedStoryOpener opener = new FeedStoryOpener(stories);

        opener.openNew();
        opener.onReady();
        opener.poll();

        assertThat(stories.opened).isZero();
        assertThat(stories.created).isZero();
    }

    /**
     * Parent constructor only stores its arguments, so the nulls stay unused
     * while these overrides record briefing writes.
     */
    private static final class RecordingStories extends StoryService {
        private int opened;
        private int created;

        private RecordingStories() {
            super(null, null, null, null, null, null, null, null);
        }

        @Override
        public boolean openHeadline(String title, String url) {
            opened++;
            return true;
        }

        @Override
        public StoryDto create(CreateStoryRequest request) {
            created++;
            return null;
        }
    }
}
