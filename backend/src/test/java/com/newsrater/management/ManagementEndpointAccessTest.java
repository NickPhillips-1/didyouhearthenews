package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.config.FeatureFlags;
import java.time.Instant;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Every endpoint behind the redesigned Management pages is administrator-only, enforced on the server.
 * While {@code news-rater.flags.management-writes} is false nothing that changes what readers see can
 * be applied, and the answers that only record monitoring data stay available (plan decision 1).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:management-worker-a;DB_CLOSE_DELAY=-1",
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
class ManagementEndpointAccessTest {

    private static final List<String> READS = List.of(
            "/api/management/dashboard",
            "/api/management/counts",
            "/api/management/stories",
            "/api/management/stories/s1",
            "/api/management/stories/s1/development",
            "/api/management/coverage",
            "/api/management/news-sources",
            "/api/management/news-sources/test-desk",
            "/api/management/review-items",
            "/api/management/review-history",
            "/api/management/recent-activity",
            "/api/management/recent-activity/summary",
            "/api/management/recent-activity/volume",
            "/api/management/health",
            "/api/management/health/series",
            "/api/management/health/availability",
            "/api/management/health/services/COLLECTION");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private ManagementIndex index;

    private ManagementFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new ManagementFixtures(jdbc);
        fixtures.clean();
        index.changed();
        flags.setCluster(false);
        flags.setManagementWrites(false);
    }

    @AfterEach
    void tearDown() {
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    @Test
    void anonymousGetsUnauthorizedOnEveryManagementEndpoint() throws Exception {
        for (String path : READS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        for (MockHttpServletRequestBuilder write : writes()) {
            mvc.perform(write).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void aReaderIsForbiddenOnEveryManagementEndpoint() throws Exception {
        MockHttpSession reader = ManagementFixtures.signup(mvc, "reader@example.test");
        for (String path : READS) {
            mvc.perform(get(path).session(reader))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Administrators only."));
        }
        for (MockHttpServletRequestBuilder write : writes()) {
            mvc.perform(write.session(reader)).andExpect(status().isForbidden());
        }
    }

    @Test
    void anAdministratorReadsEveryPage() throws Exception {
        long story = fixtures.manualStory("Pasted story", Instant.parse("2026-12-10T08:00:00Z"));
        fixtures.publicArticle(story, "https://paste.example/a", "paste.example", null, "Pasted story");
        fixtures.publisher("test-desk", "Test Desk", "desk.example", true, true);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        for (String path : READS) {
            mvc.perform(get(path.replace("/stories/s1", "/stories/s" + story)).session(admin))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void readOnlyModeBlocksChangesAndKeepsVerdictsAvailable() throws Exception {
        fixtures.heldGroups(pipeline, 1, 2);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        Long membership = jdbc.queryForObject(
                "SELECT MIN(membership_key) FROM cluster.fact_membership WHERE state = 'PENDING'", Long.class);
        String item = "held-" + membership;
        String storyRef = "e" + jdbc.queryForObject("SELECT MIN(event_key) FROM cluster.dim_event", Long.class);

        mvc.perform(post("/api/management/changes")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"HIDE_STORY\",\"storyRef\":\"" + storyRef + "\",\"reason\":\"test\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Production changes are off."));
        mvc.perform(post("/api/management/changes/1/undo").session(admin))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Production changes are off."));
        mvc.perform(post("/api/management/changes/preview")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"HIDE_STORY\",\"storyRef\":\"" + storyRef + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.blockedReason").value("READ_ONLY"));

        mvc.perform(post("/api/management/review-items/" + item + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"BELONG_TOGETHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("BLOCKED_READ_ONLY"));
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership WHERE state = 'APPROVED'"))
                .isEqualTo(1);

        mvc.perform(post("/api/management/review-items/" + item + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"NOT_SURE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("RECORDED"));
        assertThat(fixtures.count(
                "SELECT COUNT(*) FROM cluster.fact_correction WHERE kind = 'NOT_SURE' AND review_verdict = TRUE"))
                .isEqualTo(1);
    }

    @Test
    void anAdministratorWithWritesOnAppliesTheChangeAndRecordsTheOriginalDecision() throws Exception {
        fixtures.heldGroups(pipeline, 1, 2);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        Long membership = jdbc.queryForObject(
                "SELECT MIN(membership_key) FROM cluster.fact_membership WHERE state = 'PENDING'", Long.class);
        flags.setManagementWrites(true);
        mvc.perform(post("/api/management/review-items/held-" + membership + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"DIFFERENT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE kind = 'REJECT_ARTICLE' AND review_verdict = TRUE AND grouping_correction = FALSE
                  AND original_decision = 'REVIEW'
                """)).isEqualTo(1);
    }

    private static List<MockHttpServletRequestBuilder> writes() {
        return List.of(
                post("/api/management/changes/preview")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"HIDE_STORY\"}"),
                post("/api/management/changes")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"HIDE_STORY\"}"),
                post("/api/management/changes/1/undo"),
                post("/api/management/review-items/held-1/answer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"NOT_SURE\"}"),
                post("/api/management/news-sources/test-desk/approve"),
                post("/api/management/health/check")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"CHECK\"}"),
                post("/api/management/health/services/COLLECTION/retry")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"RETRY\",\"jobId\":\"1\"}"),
                post("/api/management/health/incidents/1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"UPDATE\",\"status\":\"IDENTIFIED\"}"));
    }
}
