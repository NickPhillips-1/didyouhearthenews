package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

/** Grouping, no-op coverage, and the audit row itself staying put. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:activity-feed;DB_CLOSE_DELAY=-1;MODE=REGULAR",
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
class ManagementActivityFeedTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EvaluationStore settings;

    @Autowired
    private ManagementIndex index;

    private final ObjectMapper json = new ObjectMapper();

    private ManagementFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        index.changed();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void groupsASharedPassKeepsEveryAuditAndHidesAnUnchangedCoverageRow() throws Exception {
        Instant at = Instant.parse("2026-12-18T15:00:00Z");
        audit(7, "ASSIGN", "c-pass", at);
        audit(7, "ASSIGN", "c-pass", at.plusSeconds(1));
        audit(7, "ASSIGN", "c-pass", at.plusSeconds(2));
        audit(8, "ASSIGN", null, at.plusSeconds(3));
        audit(8, "ASSIGN", null, at.plusSeconds(4));
        distribution(1, "BASELINE", 0, 0, 0, 0, at.minusSeconds(10));
        distribution(1, "PUBLISH", 0, 0, 0, 0, at);
        distribution(1, "PUBLISH", 1, 0, 1, 0, at.plusSeconds(5));

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode feed = read("/api/management/recent-activity?size=50", admin);
        assertThat(feed.get("items").toString()).doesNotContain("NaN");
        long joined = 0;
        boolean sawCounts = false;
        for (JsonNode item : feed.get("items")) {
            if ("e7".equals(text(item, "storyRef")) && "ARTICLE_JOINED".equals(text(item, "type"))) {
                joined++;
                assertThat(item.get("related").asInt()).isEqualTo(3);
                assertThat(item.get("count").asInt()).isEqualTo(3);
            }
            if ("e8".equals(text(item, "storyRef"))) {
                assertThat(item.get("related").isNull()).isTrue();
            }
            if ("COVERAGE_UPDATED".equals(text(item, "type"))) {
                sawCounts = true;
                assertThat(item.get("updatedValue").asText()).contains("n:1,0,0,0,1");
                assertThat(item.get("previousValue").asText()).contains("n:0,0,0,0,0");
            }
        }
        assertThat(joined).isEqualTo(1);
        assertThat(sawCounts).isTrue();
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit WHERE event_key = 7")).isEqualTo(3);

        String groupId = null;
        for (JsonNode item : feed.get("items")) {
            if ("e7".equals(text(item, "storyRef"))) {
                groupId = item.get("id").asText();
            }
        }
        JsonNode detail = read("/api/management/recent-activity/" + groupId, admin);
        assertThat(detail.get("events")).hasSize(3);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit")).isEqualTo(5);

        mvc.perform(delete("/api/management/recent-activity/" + groupId).session(admin))
                .andExpect(status().isMethodNotAllowed());
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit")).isEqualTo(5);
    }

    @Test
    void aReaderCannotReadActivityAndASettingChangeKeepsItsPreviousValue() throws Exception {
        MockHttpSession reader = ManagementFixtures.signup(mvc, "reader@example.test");
        mvc.perform(get("/api/management/recent-activity/summary").session(reader)).andExpect(status().isForbidden());

        Instant now = Instant.parse("2026-12-18T16:00:00Z");
        settings.saveSetting("evaluation.daily-pairs", 12, "admin@example.test", now);
        settings.saveSetting("evaluation.daily-pairs", 12, "admin@example.test", now.plusSeconds(1));
        settings.saveSetting("evaluation.daily-pairs", 15, "admin@example.test", now.plusSeconds(2));
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_config_audit")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT previous_value FROM cluster.fact_config_audit ORDER BY config_key DESC FETCH FIRST 1 ROW ONLY",
                String.class)).isEqualTo("12");

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode feed = read("/api/management/recent-activity?focus=IMPORTANT", admin);
        assertThat(feed.get("items").toString()).contains("CONFIG_CHANGED");
        JsonNode summary = read("/api/management/recent-activity/summary?from=2026-12-18T00:00:00Z", admin);
        assertThat(summary.get("events").asLong()).isPositive();
        JsonNode volume = read("/api/management/recent-activity/volume?metric=AUTOMATIC&range=24h", admin);
        assertThat(volume.get("points").size()).isEqualTo(24);
        assertThat(volume.get("bucket").asText()).isEqualTo("HOUR");

        String configId = null;
        for (JsonNode item : feed.get("items")) {
            if ("CONFIG_CHANGED".equals(text(item, "type"))) {
                configId = item.get("id").asText();
            }
        }
        assertThat(configId).isNotNull();
        JsonNode detail = read("/api/management/recent-activity/" + configId, admin);
        assertThat(detail.get("item").get("id").asText()).isEqualTo(configId);
        assertThat(detail.get("item").get("type").asText()).isEqualTo("CONFIG_CHANGED");
    }

    private void audit(long eventKey, String action, String correlation, Instant at) {
        jdbc.update("""
                INSERT INTO cluster.fact_audit (action, event_key, actor, occurred_at, correlation_id)
                VALUES (?, ?, 'cluster', ?, ?)
                """, action, eventKey, ts(at), correlation);
    }

    private void distribution(long eventKey, String reason, int left, int center, int right, int untracked, Instant at) {
        int tracked = left + center + right;
        jdbc.update("""
                INSERT INTO cluster.fact_distribution (
                    event_key, member_version, left_count, lean_left_count, center_count, lean_right_count,
                    right_count, untracked_count, tracked_total, left_pct, center_pct, right_pct,
                    reason_code, occurred_at)
                VALUES (?, 1, ?, 0, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                eventKey, left, center, right, untracked, tracked,
                tracked == 0 ? 0 : left * 100 / tracked,
                tracked == 0 ? 0 : center * 100 / tracked,
                tracked == 0 ? 0 : right * 100 / tracked,
                reason, ts(at));
    }

    private JsonNode read(String path, MockHttpSession session) throws Exception {
        String body = mvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
