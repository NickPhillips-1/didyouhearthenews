package com.newsrater.cluster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.config.FeatureFlags;
import com.newsrater.management.ManagementFixtures;
import com.newsrater.management.ManagementIndex;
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
import org.springframework.test.web.servlet.MvcResult;

/**
 * An applied answer on a held article is remembered on that story. Undo drops it, and a reversed
 * lesson does not change the next decision. "I'm not sure" and read-only mode write nothing.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cluster-lessons;DB_CLOSE_DELAY=-1",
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
class ClusterLessonTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private ClusterEngine engine;

    @Autowired
    private ClusterStore store;

    @Autowired
    private ManagementIndex index;

    private final ObjectMapper json = new ObjectMapper();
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
    void belongingTogetherIsRememberedUntilTheAnswerIsUndone() throws Exception {
        Held held = hold();
        flags.setManagementWrites(true);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        assertThat(decide(held).kind()).isEqualTo(ClusterDecision.Kind.REVIEW);

        MvcResult answered = mvc.perform(post("/api/management/review-items/held-" + held.membership() + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"BELONG_TOGETHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"))
                .andReturn();
        long changeId = json.readTree(answered.getResponse().getContentAsString()).get("changeId").asLong();

        assertThat(count("SELECT COUNT(*) FROM cluster.fact_lesson WHERE polarity = 'ACCEPT' AND reversed_at IS NULL"))
                .isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE kind = 'APPROVE_ARTICLE' AND grouping_correction = FALSE AND review_verdict = TRUE
                """)).isEqualTo(1);
        assertThat(decide(held).kind()).isEqualTo(ClusterDecision.Kind.ASSIGN);

        mvc.perform(post("/api/management/changes/" + changeId + "/undo").session(admin))
                .andExpect(status().isOk());

        assertThat(count("SELECT COUNT(*) FROM cluster.fact_lesson WHERE reversed_at IS NULL")).isZero();
        assertThat(count("SELECT COUNT(*) FROM cluster.fact_lesson WHERE reversed_at IS NOT NULL")).isEqualTo(1);
        assertThat(store.loadEvent(held.eventKey()).lessons()).isEmpty();
        assertThat(decide(held).kind()).isEqualTo(ClusterDecision.Kind.REVIEW);
    }

    @Test
    void aDifferentStoryIsNotHeldAgain() throws Exception {
        Held held = hold();
        flags.setManagementWrites(true);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(post("/api/management/review-items/held-" + held.membership() + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"DIFFERENT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        assertThat(count("SELECT COUNT(*) FROM cluster.fact_lesson WHERE polarity = 'REJECT' AND reversed_at IS NULL"))
                .isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE kind = 'REJECT_ARTICLE' AND grouping_correction = FALSE
                """)).isEqualTo(1);
        assertThat(decide(held).kind()).isEqualTo(ClusterDecision.Kind.CREATE);
    }

    @Test
    void notSureAndReadOnlyWriteNoLesson() throws Exception {
        Held held = hold();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(post("/api/management/review-items/held-" + held.membership() + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"BELONG_TOGETHER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("BLOCKED_READ_ONLY"));
        mvc.perform(post("/api/management/review-items/held-" + held.membership() + "/answer")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"NOT_SURE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("RECORDED"));

        assertThat(count("SELECT COUNT(*) FROM cluster.fact_lesson")).isZero();
    }

    private Held hold() {
        fixtures.heldGroups(pipeline, 1, 1);
        index.changed();
        Long membership = jdbc.queryForObject(
                "SELECT membership_key FROM cluster.fact_membership WHERE state = 'PENDING'", Long.class);
        Long eventKey = jdbc.queryForObject(
                "SELECT event_key FROM cluster.fact_membership WHERE membership_key = ?", Long.class, membership);
        String subject = jdbc.queryForObject("""
                SELECT f.object_tokens
                FROM cluster.fact_membership m
                JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = 'hashing-v1'
                WHERE m.membership_key = ?
                """, String.class, membership);
        return new Held(membership, eventKey, subject);
    }

    private ClusterDecision decide(Held held) {
        HeadlineFeatures later = engine.analyze("passes " + held.subject());
        later = later.withVector(engine.embed(later.normalized()));
        return engine.decide(later, java.util.List.of(store.loadEvent(held.eventKey())), Instant.now());
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }

    private record Held(long membership, long eventKey, String subject) {
    }
}
