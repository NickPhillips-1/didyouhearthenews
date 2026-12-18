package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.config.FeatureFlags;
import java.time.Duration;
import java.time.Instant;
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

/**
 * Audit (a): the administrator saw a 751% "manual correction rate" because 2,576 rejections of held
 * articles were divided by 343 automatic decisions. "Stories I corrected" is distinct reviewed stories
 * that needed a correction over distinct reviewed stories, so it can never exceed 1, and the total
 * number of correction actions is a separate figure.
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
class StoriesCorrectedTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private CorrectionStats stats;

    private final ObjectMapper json = new ObjectMapper();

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
        flags.setCluster(false);
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectingHeldArticlesInBulkLeavesTheRateAtZeroAndNeverAboveOne() throws Exception {
        fixtures.heldGroups(pipeline, 6, 4);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        flags.setManagementWrites(true);
        mvc.perform(post("/api/cluster/review/all").session(admin)).andExpect(status().isNoContent());
        flags.setManagementWrites(false);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'REJECT'")).isEqualTo(24);

        JsonNode corrected = metric(admin, "stories_corrected");
        assertThat(corrected.get("currentNumerator").asLong()).isZero();
        assertThat(corrected.get("currentSample").asLong()).as("reviewed stories").isEqualTo(6);
        assertThat(corrected.get("current").asDouble()).isZero();
        assertThat(corrected.get("current").asDouble()).isLessThanOrEqualTo(1.0);

        Instant now = Instant.now();
        Instant from = now.minus(Duration.ofDays(7));
        assertThat(stats.correctionActions(from, now)).as("correction actions are counted apart").isZero();
        assertThat(stats.reviewVerdicts(from, now)).isEqualTo(24);

        flags.setCluster(true);
        mvc.perform(get("/api/cluster/watch").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corrections").value(0))
                .andExpect(jsonPath("$.decisions").value(6))
                .andExpect(jsonPath("$.correctionRate").value(0.0));
    }

    @Test
    void removingAnAutomaticallyGroupedArticleCountsItsStoryOnceHoweverManyActions() throws Exception {
        twoAutomaticMembers();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        String storyRef = jdbc.queryForObject("""
                SELECT CASE WHEN story_key IS NULL THEN 'e' || event_key ELSE 's' || story_key END
                FROM cluster.dim_event ORDER BY event_key FETCH FIRST 1 ROW ONLY
                """, String.class);
        Long joined = jdbc.queryForObject("""
                SELECT m.article_key FROM cluster.fact_membership m
                JOIN cluster.fact_audit a ON a.article_key = m.article_key
                WHERE m.state = 'APPROVED' AND a.actor = 'cluster' AND a.action IN ('ASSIGN', 'DEDUPE')
                ORDER BY m.article_key FETCH FIRST 1 ROW ONLY
                """, Long.class);
        assertThat(joined).as("the engine grouped a second article").isNotNull();

        flags.setManagementWrites(true);
        mvc.perform(post("/api/management/changes")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"REMOVE_ARTICLE\",\"storyRef\":\"" + storyRef + "\",\"articleId\":"
                                + joined + ",\"reason\":\"different event\"}"))
                .andExpect(status().isOk());
        flags.setManagementWrites(false);

        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE kind = 'REMOVE_ARTICLE' AND grouping_correction = TRUE
                  AND original_decision IN ('ASSIGN', 'DEDUPE')
                """)).as("the original algorithm decision is kept").isEqualTo(1);

        JsonNode corrected = metric(admin, "stories_corrected");
        assertThat(corrected.get("currentNumerator").asLong()).isEqualTo(1);
        assertThat(corrected.get("currentSample").asLong()).isEqualTo(1);
        assertThat(corrected.get("current").asDouble()).isEqualTo(1.0);
    }

    @Test
    void theRateIsNullWhenNoStoryWasReviewed() throws Exception {
        long story = fixtures.manualStory("Pasted story", Instant.parse("2026-12-10T08:00:00Z"));
        fixtures.publicArticle(story, "https://paste.example/a", "paste.example", null, "Pasted story");
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        JsonNode corrected = metric(admin, "stories_corrected");
        assertThat(corrected.get("currentSample").asLong()).isZero();
        assertThat(corrected.get("current").isNull()).as("no denominator means not available").isTrue();
        assertThat(corrected.get("change").isNull()).isTrue();
    }

    /** A group the engine opened, plus a second article it grouped there on its own. */
    private void twoAutomaticMembers() {
        fixtures.publisher("test-desk", "Test Desk", "desk.example", true, true);
        Instant published = Instant.now().minus(Duration.ofHours(2));
        String headline = "zqalion zqatiger zqabear";
        fixtures.collected("test-desk", "https://desk.example/core", headline, published, Instant.now());
        fixtures.collected("test-desk", "https://desk.example/copy", headline, published.plusSeconds(120),
                Instant.now());
        pipeline.run();
    }

    private JsonNode metric(MockHttpSession admin, String code) throws Exception {
        JsonNode dashboard = json.readTree(mvc.perform(get("/api/management/dashboard").session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        for (JsonNode metric : dashboard.get("grouping").get("metrics")) {
            if (code.equals(metric.get("code").asText())) {
                return metric;
            }
        }
        throw new AssertionError(code + " is missing from the grouping summary");
    }
}
