package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementHealthSeriesDto;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementProcessDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

/** System health uses stored runs, leaves gaps empty, and does not resolve an incident on acknowledgement. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:health-report;DB_CLOSE_DELAY=-1",
        "spring.task.scheduling.enabled=false",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.flags.monitoring=false",
        "news-rater.admin.emails=admin@example.test",
        "server.port=0"
})
@AutoConfigureMockMvc
class ManagementHealthReportTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ManagementIndex index;

    @Autowired
    private ManagementHealthService health;

    @Autowired
    private ManagementHealthHistoryService history;

    @Autowired
    private HealthIncidentService incidents;

    private final ObjectMapper json = new ObjectMapper();

    private ManagementFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        index.changed();
        flags.setIngest(false);
        flags.setCluster(false);
        flags.setManagementWrites(false);
    }

    @AfterEach
    void tearDown() {
        flags.setIngest(false);
        flags.setCluster(false);
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    @Test
    void aPausedEngineIsDegradedAndAQuietSuccessIsNotAFailure() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode body = json.readTree(mvc.perform(get("/api/management/health").session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(body.get("summary").get("status").asText()).isEqualTo("DEGRADED");
        assertThat(body.get("summary").get("checksFresh").asBoolean()).isTrue();
        assertThat(body.get("processes")).hasSize(8);
        assertThat(body.toString()).doesNotContain("NaN").doesNotContain("Infinity");

        flags.setIngest(true);
        fixtures.publisher("test-desk", "Test Desk", "desk.example", true, true);
        Instant finished = Instant.now().minus(Duration.ofMinutes(1));
        run("test-desk-feed", "SUCCEEDED", finished.minus(Duration.ofSeconds(10)), finished, 0);
        JsonNode collection = json.readTree(mvc.perform(get("/api/management/health").session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .get("processes").get(0);
        assertThat(collection.get("code").asText()).isEqualTo("COLLECTION");
        assertThat(collection.get("status").asText()).isEqualTo("WORKING");
        assertThat(collection.get("completed").asLong()).isEqualTo(1);
        assertThat(collection.get("failed").asLong()).isZero();
    }

    @Test
    void chartsLeaveGapsEmptyAndDoNotInventPercentiles() {
        Instant hour = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS).plus(Duration.ofMinutes(10));
        List<Long> samples = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            Instant end = hour.plusSeconds(i);
            run("test-desk-feed", "SUCCEEDED", end.minusMillis(i), end, 0);
            samples.add((long) i);
        }
        Instant lone = hour.minus(Duration.ofHours(5));
        run("test-desk-feed", "FAILED", lone.minus(Duration.ofSeconds(10)), lone, 0);

        List<Long> pooled = new ArrayList<>(samples);
        pooled.add(10_000L);
        ManagementHealthSeriesDto latency = history.series("COLLECTION", "latency", "24h");
        assertThat(latency.p95()).isEqualTo(HealthRules.percentiles(pooled).p95());
        assertThat(latency.p95()).isNotEqualTo(HealthRules.percentiles(samples).p95());
        assertThat(latency.percentileSample()).isEqualTo(26);
        assertThat(latency.points().stream().filter(point -> point.value() == null).count()).isPositive();
        assertThat(pointAt(latency, lone).value()).isNull();
        assertThat(pointAt(latency, hour).value()).isEqualTo(HealthRules.percentiles(samples).p95());

        ManagementHealthSeriesDto succeeded = history.series("COLLECTION", "succeeded", "24h");
        assertThat(pointAt(succeeded, hour).value()).isEqualTo(25);
        assertThat(pointAt(succeeded, hour.minus(Duration.ofHours(3))).value()).isNull();
        ManagementHealthSeriesDto throughput = history.series("COLLECTION", "throughput", "24h");
        assertThat(pointAt(throughput, hour).value()).isZero();

        ManagementHealthSeriesDto pending = history.series("COLLECTION", "pending", "24h");
        assertThat(pending.current()).isNull();
        assertThat(pending.note()).contains("not stored");
        ManagementHealthSeriesDto endToEnd = history.series("GROUPING", "e2e", "7d");
        assertThat(endToEnd.current()).isNull();
        assertThat(endToEnd.note()).contains("not recorded");

        var availability = history.availability().services().stream()
                .filter(service -> "COLLECTION".equals(service.service())).findFirst().orElseThrow();
        assertThat(availability.availability()).isNotNull().isLessThan(0.5);
        assertThat(availability.gapSeconds()).isPositive();
        assertThat(availability.intervals()).anyMatch(interval -> "UNKNOWN".equals(interval.status()));
        assertThat(availability.intervals()).anyMatch(interval -> "DEGRADED".equals(interval.status())
                || "FAILED".equals(interval.status()));
    }

    @Test
    void acknowledgingAnIncidentDoesNotResolveItAndARetryNeedsAClearLane() throws Exception {
        Instant now = Instant.now();
        incidents.sync(List.of(process("COLLECTION", "FAILED", "Most recent collection attempts failed.")), now);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_ops_incident WHERE resolved_at IS NULL")).isEqualTo(1);
        long id = jdbc.queryForObject("SELECT incident_key FROM cluster.fact_ops_incident", Long.class);
        incidents.updateStatus(id, "IDENTIFIED", "admin@example.test");
        assertThat(jdbc.queryForObject("SELECT status FROM cluster.fact_ops_incident WHERE incident_key = ?", String.class, id))
                .isEqualTo("IDENTIFIED");
        assertThat(jdbc.queryForObject("SELECT resolved_at FROM cluster.fact_ops_incident WHERE incident_key = ?",
                Object.class, id)).isNull();

        incidents.sync(List.of(), now.plusSeconds(1));
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_ops_incident")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT resolved_at FROM cluster.fact_ops_incident WHERE incident_key = ?",
                Object.class, id)).isNotNull();

        incidents.sync(List.of(process("COLLECTION", "FAILED", "Most recent collection attempts failed.")), now.plusSeconds(2));
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_ops_incident")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT resolved_at FROM cluster.fact_ops_incident WHERE incident_key = ?",
                Object.class, id)).isNull();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        mvc.perform(get("/api/management/health/series")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/management/health/check").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"CHECK\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").exists());
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_admin_action WHERE action = 'HEALTH_CHECK'")).isEqualTo(1);

        flags.setManagementWrites(true);
        mvc.perform(post("/api/management/health/services/GROUPING/retry").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"RETRY\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/management/health/incidents/" + id).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirm\":\"UPDATE\",\"status\":\"RESOLVED\"}"))
                .andExpect(status().isBadRequest());

        long failed = run("test-desk-feed", "FAILED", now.minusSeconds(30), now.minusSeconds(20), 0);
        long runsBefore = fixtures.count("SELECT COUNT(*) FROM ingest.fact_ingestion_run");
        Instant leaseUntil = now.plus(Duration.ofMinutes(5));
        jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation, inserted_at, updated_at,
                    inserted_by, updated_by, record_version)
                VALUES (?, 'other', ?, 1, ?, ?, 'test', 'test', 1)
                """, "test-desk-feed", ManagementFixtures.ts(leaseUntil), ManagementFixtures.ts(now), ManagementFixtures.ts(now));
        mvc.perform(post("/api/management/health/services/COLLECTION/retry").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirm\":\"RETRY\",\"jobId\":\"" + failed + "\"}"))
                .andExpect(status().isConflict());
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest.fact_ingestion_run")).isEqualTo(runsBefore);
    }

    private long run(String source, String status, Instant started, Instant finished, int updated) {
        jdbc.update("""
                INSERT INTO ingest.fact_ingestion_run (
                    source_code, status, started_at, finished_at, updated_count, unchanged_count, reject_count,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, 0, 0, ?, ?, 'test', 'test', 1)
                """, source, status, ManagementFixtures.ts(started), ManagementFixtures.ts(finished), updated,
                ManagementFixtures.ts(finished), ManagementFixtures.ts(finished));
        Long key = jdbc.queryForObject("SELECT MAX(run_key) FROM ingest.fact_ingestion_run WHERE source_code = ?",
                Long.class, source);
        return key == null ? 0L : key;
    }

    private static ManagementPointDto pointAt(ManagementHealthSeriesDto series, Instant at) {
        long size = 3_600L;
        long bucket = Math.floorDiv(at.getEpochSecond(), size) * size;
        return series.points().stream()
                .filter(point -> Instant.parse(point.at()).getEpochSecond() == bucket)
                .findFirst()
                .orElseThrow();
    }

    private static ManagementProcessDto process(String code, String status, String reason) {
        return new ManagementProcessDto(code, status, null, 1L, 2L, null, null, List.of(), null, reason,
                null, null, null, 0.5, null, "24H", "runs", true);
    }
}
