package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterPublisher;
import com.newsrater.cluster.ClusterStore;
import com.newsrater.cluster.DistributionRecorder;
import com.newsrater.ingest.IngestPageApplied;
import com.newsrater.service.StoryService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The two grouping failures the audit found in the dev log, both closing a collection run as failed
 * with {@code code=DuplicateKeyException} even though the collected page had committed.
 *
 * <p>The root cause is that grouping runs both inside the collection commit hook and on its own poll,
 * so two passes could read the same unlabelled headline; the second one inserted its features again
 * and broke {@code uq_feature_article_version} on {@code cluster.fact_feature}. The reporting bug is
 * that any grouping failure travelled back into the collection run, which had committed its page and
 * succeeded. A grouping failure now records a failed grouping task and leaves the headline for the
 * next poll, and nothing extra is published.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:grouping-failure;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=true",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.flags.monitoring=false",
        // No background poll: these tests drive every pass themselves.
        "news-rater.ingest.poll-delay=3600000",
        "server.port=0"
})
@Import(ManagementMonitoringGroupingFailureTest.BreakablePublishing.class)
class ManagementMonitoringGroupingFailureTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private ClusterStore clusters;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private BreakablePublisher publisher;

    private ManagementFixtures fixtures;

    @BeforeEach
    void seed() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        fixtures.publisher("test-wire", "Test Wire", "testwire.example", true, true);
        publisher.failing = false;
    }

    @Test
    void theSameUnlabelledHeadlineSeenByTwoPassesIsDecidedOnceAndThrowsNothing() {
        long article = fixtures.collected("test-wire", "https://testwire.example/one",
                "Governor signs the water bill", Instant.parse("2026-12-17T12:00:00Z"),
                Instant.parse("2026-12-17T12:01:00Z"));
        List<ClusterStore.Incoming> unlabeled = clusters.unlabeled();
        assertThat(unlabeled).hasSize(1);
        ClusterStore.Incoming row = unlabeled.get(0);

        // Two overlapping passes: both hold the same row, read before either of them committed.
        pipeline.accept(row, new int[6]);
        assertThatCode(() -> pipeline.accept(row, new int[6])).doesNotThrowAnyException();

        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", article))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_feature WHERE article_key = ?", article))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.dim_event")).isEqualTo(1);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE article_key = ? AND actor = 'cluster' AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'REVIEW')
                """, article)).isEqualTo(1);
    }

    @Test
    void aGroupingFailureIsRecordedAsAFailedGroupingTaskAndNotAFailedCollectionRun() {
        long run = succeededRun();
        fixtures.collected("test-wire", "https://testwire.example/two", "City council approves the levy",
                Instant.parse("2026-12-17T13:00:00Z"), Instant.parse("2026-12-17T13:01:00Z"));
        publisher.failing = true;

        // The audit's path: the commit hook runs grouping inside the collection call.
        assertThatCode(() -> events.publishEvent(new IngestPageApplied("test-wire-feed")))
                .doesNotThrowAnyException();

        assertThat(jdbc.queryForObject(
                "SELECT status FROM ingest.fact_ingestion_run WHERE run_key = ?", String.class, run))
                .isEqualTo("SUCCEEDED");
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM cluster.fact_job_run WHERE job = 'GROUPING' AND status = 'FAILED'
                """)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT error_code FROM cluster.fact_job_run
                WHERE job = 'GROUPING' AND status = 'FAILED' ORDER BY job_key DESC FETCH FIRST 1 ROWS ONLY
                """, String.class)).contains("DuplicateKeyException");
    }

    @Test
    void aFailedGroupingPassPublishesNothingAndLeavesTheHeadlineForTheNextPoll() {
        long article = fixtures.collected("test-wire", "https://testwire.example/three",
                "Mayor names a new chief", Instant.parse("2026-12-17T14:00:00Z"),
                Instant.parse("2026-12-17T14:01:00Z"));
        publisher.failing = true;

        events.publishEvent(new IngestPageApplied("test-wire-feed"));

        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.dim_story")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", article))
                .isZero();
        assertThat(clusters.unlabeled()).hasSize(1);

        // The next poll, with publishing working again, finishes the job the failed pass left.
        publisher.failing = false;
        pipeline.run();

        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", article))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.dim_story")).isEqualTo(1);
    }

    private long succeededRun() {
        jdbc.update("""
                INSERT INTO ingest.fact_ingestion_run (
                    source_code, status, started_at, finished_at, updated_count, unchanged_count, reject_count,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('test-wire-feed', 'SUCCEEDED', ?, ?, 1, 0, 0, ?, ?, 'test', 'test', 1)
                """,
                ManagementFixtures.ts(Instant.parse("2026-12-17T13:00:30Z")),
                ManagementFixtures.ts(Instant.parse("2026-12-17T13:01:00Z")),
                ManagementFixtures.ts(Instant.parse("2026-12-17T13:01:00Z")),
                ManagementFixtures.ts(Instant.parse("2026-12-17T13:01:00Z")));
        Long key = jdbc.queryForObject("SELECT MAX(run_key) FROM ingest.fact_ingestion_run", Long.class);
        return key == null ? 0L : key;
    }

    /** Publishing that can be made to fail the way the dev log recorded it. */
    static class BreakablePublisher extends ClusterPublisher {

        boolean failing;

        BreakablePublisher(ClusterStore store, StoryService stories, DistributionRecorder distributions) {
            super(store, stories, distributions);
        }

        @Override
        public void publish(long eventKey, String reason, Long articleKey) {
            if (failing) {
                throw new DuplicateKeyException("uq_membership_article");
            }
            super.publish(eventKey, reason, articleKey);
        }
    }

    @TestConfiguration
    static class BreakablePublishing {

        @Bean
        @Primary
        BreakablePublisher breakablePublisher(
                ClusterStore store, StoryService stories, DistributionRecorder distributions) {
            return new BreakablePublisher(store, stories, distributions);
        }
    }
}
