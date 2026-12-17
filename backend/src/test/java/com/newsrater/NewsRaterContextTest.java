package com.newsrater;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.config.FeatureFlags;
import com.newsrater.repository.StoryRepository;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:bootcheck;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.watch=false",
        "news-rater.flags.watch-seed=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "server.port=0"
})
class NewsRaterContextTest {

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private StoryRepository stories;

    @Autowired
    private DataSource dataSource;

    @Test
    void bootsAgainstThePublicStarWithIngestOff() {
        assertThat(flags.isIngest()).isFalse();
        assertThat(flags.isCluster()).isFalse();
        assertThat(flags.isWatch()).isFalse();
        assertThat(flags.isWatchSeed()).isFalse();
        assertThat(flags.isOffice()).isFalse();
        assertThat(flags.isOfficeSeed()).isFalse();
        assertThat(stories.count()).isZero();
        Integer leanSamples = new JdbcTemplate(dataSource).queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = 'LEAN' AND TABLE_NAME = 'SAMPLE'
                """, Integer.class);
        assertThat(leanSamples).isEqualTo(1);
        Integer clusterEvents = new JdbcTemplate(dataSource).queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = 'CLUSTER' AND TABLE_NAME = 'DIM_EVENT'
                """, Integer.class);
        assertThat(clusterEvents).isEqualTo(1);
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
        assertThat(flags.isCluster()).isFalse();
        assertThat(flags.isWatch()).isFalse();
        assertThat(flags.isWatchSeed()).isFalse();
        assertThat(flags.isOffice()).isFalse();
        assertThat(flags.isOfficeSeed()).isFalse();
    }
}
