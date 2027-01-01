package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.newsrater.cluster.ClusterPipeline;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The administrator's requirement that measuring the platform can never interrupt running it. The two
 * stores behind monitoring and evaluation are replaced with ones that fail on every read; collecting,
 * grouping, and publishing have to carry on, and each failure has to show up as a failed task with its
 * code rather than as a silent gap.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:monitor-isolation;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=true",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.flags.monitoring=true",
        // Long enough that no scheduled pass runs while the test drives the jobs by hand.
        "news-rater.monitoring.initial-delay=PT1H",
        "news-rater.monitoring.snapshot-delay=PT1H",
        "news-rater.evaluation.check-delay=PT1H",
        // No background poll: these tests drive every pass themselves.
        "news-rater.ingest.poll-delay=3600000",
        "server.port=0"
})
@Import(ManagementMonitoringIsolationTest.BrokenStores.class)
class ManagementMonitoringIsolationTest {

    private static final String DOWN = "the measurement store is down";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private MonitoringJob monitoring;

    @Autowired
    private EvaluationSampler sampler;

    @Autowired
    private BenchmarkRunner benchmark;

    private ManagementFixtures fixtures;

    @BeforeEach
    void seed() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        fixtures.publisher("test-wire", "Test Wire", "testwire.example", true, true);
    }

    @Test
    void aFailingMeasurementLeavesCollectingGroupingAndPublishingAlone() {
        long article = fixtures.collected("test-wire", "https://testwire.example/one",
                "Federal Reserve holds interest rates", Instant.parse("2026-12-17T12:00:00Z"),
                Instant.parse("2026-12-17T12:01:00Z"));
        long run = succeededRun("2026-12-17T12:01:00Z");

        assertThatCode(() -> monitoring.snapshot()).doesNotThrowAnyException();
        assertThatCode(() -> pipeline.run()).doesNotThrowAnyException();

        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", article))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.dim_event")).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.dim_story")).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.fact_article")).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM ingest.fact_ingestion_run WHERE run_key = ?", String.class, run))
                .isEqualTo("SUCCEEDED");
        assertThat(failedTasks("MONITORING")).isPositive();
    }

    @Test
    void aFailingReviewDrawLeavesCollectingGroupingAndPublishingAlone() {
        fixtures.collected("test-wire", "https://testwire.example/two", "House votes on the budget",
                Instant.parse("2026-12-17T13:00:00Z"), Instant.parse("2026-12-17T13:01:00Z"));

        assertThatCode(() -> sampler.onStartup()).doesNotThrowAnyException();
        assertThatCode(() -> sampler.poll()).doesNotThrowAnyException();
        assertThatCode(() -> benchmark.onStartup()).doesNotThrowAnyException();
        assertThatCode(() -> pipeline.run()).doesNotThrowAnyException();

        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.dim_story")).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM PUBLIC.fact_article")).isEqualTo(1);
        assertThat(failedTasks("EVALUATION_SAMPLE")).isPositive();
        assertThat(failedTasks("BENCHMARK")).isPositive();
    }

    @Test
    void aFailedMeasurementIsRecordedWithTheCodeThatBrokeIt() {
        monitoring.snapshot();

        String code = jdbc.queryForObject("""
                SELECT error_code FROM cluster.fact_job_run
                WHERE job = 'MONITORING' AND status = 'FAILED'
                ORDER BY job_key DESC FETCH FIRST 1 ROWS ONLY
                """, String.class);
        assertThat(code).contains("DataAccessResourceFailureException");
    }

    @Test
    void aFailingMeasurementWritesNoMeasurementAndNoAlert() {
        monitoring.snapshot();

        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_monitor_point")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_monitor_alert")).isZero();
    }

    private long succeededRun(String finishedAt) {
        jdbc.update("""
                INSERT INTO ingest.fact_ingestion_run (
                    source_code, status, started_at, finished_at, updated_count, unchanged_count, reject_count,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('test-wire-feed', 'SUCCEEDED', ?, ?, 1, 0, 0, ?, ?, 'test', 'test', 1)
                """,
                ManagementFixtures.ts(Instant.parse(finishedAt).minusSeconds(30)),
                ManagementFixtures.ts(Instant.parse(finishedAt)),
                ManagementFixtures.ts(Instant.parse(finishedAt)),
                ManagementFixtures.ts(Instant.parse(finishedAt)));
        Long key = jdbc.queryForObject("SELECT MAX(run_key) FROM ingest.fact_ingestion_run", Long.class);
        return key == null ? 0L : key;
    }

    private long failedTasks(String job) {
        return fixtures.count(
                "SELECT COUNT(*) FROM cluster.fact_job_run WHERE job = ? AND status = 'FAILED'", job);
    }

    /** Stores that fail on every read, standing in for a database or query problem. */
    @TestConfiguration
    static class BrokenStores {

        @Bean
        @Primary
        MonitoringStore brokenMonitoringStore(JdbcTemplate jdbc) {
            return new MonitoringStore(jdbc) {
                @Override
                boolean hasPoints() {
                    throw new DataAccessResourceFailureException(DOWN);
                }

                @Override
                Instant historyStart() {
                    throw new DataAccessResourceFailureException(DOWN);
                }

                @Override
                Instant earliestActivity() {
                    throw new DataAccessResourceFailureException(DOWN);
                }

                @Override
                Map<String, Map<Instant, Agg>> compute(Instant from, Instant to, String bucket) {
                    throw new DataAccessResourceFailureException(DOWN);
                }
            };
        }

        @Bean
        @Primary
        EvaluationStore brokenEvaluationStore(JdbcTemplate jdbc) {
            return new EvaluationStore(jdbc) {
                @Override
                List<Pair> pairsOn(LocalDate day) {
                    throw new DataAccessResourceFailureException(DOWN);
                }

                @Override
                List<Pair> benchmarkPairs() {
                    throw new DataAccessResourceFailureException(DOWN);
                }

                @Override
                Integer setting(String key) {
                    throw new DataAccessResourceFailureException(DOWN);
                }
            };
        }
    }
}
