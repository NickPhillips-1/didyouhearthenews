package com.newsrater;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.config.FeatureFlags;
import com.newsrater.repository.StoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:bootcheck;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "server.port=0"
})
class NewsRaterContextTest {

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private StoryRepository stories;

    @Test
    void bootsAgainstThePublicStarWithIngestOff() {
        assertThat(flags.isIngest()).isFalse();
        assertThat(stories.count()).isZero();
    }
}

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:canarycheck;DB_CLOSE_DELAY=-1",
        "server.port=0"
})
@ActiveProfiles("canary")
class CanaryIngestFlagTest {

    @Autowired
    private FeatureFlags flags;

    @Test
    void ingestStaysOff() {
        assertThat(flags.isIngest()).isFalse();
    }
}
