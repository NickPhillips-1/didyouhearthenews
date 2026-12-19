package com.newsrater.management;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The inbox counts, the completed-review history, and a skipped daily pair. A skip is stored and
 * kept out of the accuracy estimates. History rows are not rewritten.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:management-review-inbox;DB_CLOSE_DELAY=-1",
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
class ManagementReviewInboxTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM cluster.fact_evaluation_label");
        jdbc.update("DELETE FROM cluster.fact_evaluation_pair");
        jdbc.update("DELETE FROM cluster.fact_correction");
    }

    @Test
    void readersCannotOpenTheInboxAndAnUnknownPriorityIsRefused() throws Exception {
        mvc.perform(get("/api/management/review-history")).andExpect(status().isUnauthorized());
        MockHttpSession reader = ManagementFixtures.signup(mvc, "reader-inbox@example.test");
        mvc.perform(get("/api/management/review-history").session(reader)).andExpect(status().isForbidden());
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        mvc.perform(get("/api/management/review-items").param("priority", "URGENT").session(admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void todaysCorrectionIsCountedAndKeptInTheHistory() throws Exception {
        jdbc.update("""
                INSERT INTO cluster.fact_correction (
                    kind, grouping_correction, review_verdict, answer, review_item, original_decision,
                    original_version, origin, actor, note, occurred_at, backfilled)
                VALUES ('REMOVE_ARTICLE', TRUE, TRUE, 'DIFFERENT', 'borderline-9', 'ASSIGN', 'engine-1',
                        'NEEDS_REVIEW', 'admin@example.test', 'Wrong story', CURRENT_TIMESTAMP, FALSE)
                """);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(get("/api/management/review-items").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.reviewedToday").value(1))
                .andExpect(jsonPath("$.counts.correctionsToday").value(1))
                .andExpect(jsonPath("$.counts.highPriority").value(0));
        mvc.perform(get("/api/management/review-history").param("scope", "today").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].category").value("MAY_BE_WRONG"))
                .andExpect(jsonPath("$.items[0].answer").value("DIFFERENT"))
                .andExpect(jsonPath("$.items[0].originalDecision").value("ASSIGN"))
                .andExpect(jsonPath("$.items[0].correctionApplied").value(true))
                .andExpect(jsonPath("$.items[0].algorithmVersion").value("engine-1"));
        mvc.perform(get("/api/management/review-history").param("scope", "today").param("corrections", "true").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void aSkippedPairIsStoredAndLeftOutOfAccuracy() throws Exception {
        jdbc.update("""
                INSERT INTO cluster.fact_evaluation_pair (
                    left_article_key, right_article_key, sampling_method, representative, stratum_population,
                    predicted_same, cosine, object_score, algorithm_version, sampled_on, created_at)
                VALUES (1, 2, 'RANDOM_GROUPED', TRUE, 4, TRUE, 0.5, 0.84, 'engine-1', CURRENT_DATE, CURRENT_TIMESTAMP)
                """);
        Long pairId = jdbc.queryForObject("SELECT MAX(pair_key) FROM cluster.fact_evaluation_pair", Long.class);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(post("/api/management/evaluation/pairs/" + pairId + "/label").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"SKIP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("SKIP"));
        mvc.perform(post("/api/management/evaluation/pairs/" + pairId + "/label").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/management/evaluation/today").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answered").value(1))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.matched").value(0))
                .andExpect(jsonPath("$.differed").value(0))
                .andExpect(jsonPath("$.unsure").value(0));
        mvc.perform(get("/api/management/performance").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accuracy.completedReviews").value(0))
                .andExpect(jsonPath("$.accuracy.skippedReviews").value(1))
                .andExpect(jsonPath("$.accuracy.notSureReviews").value(0))
                .andExpect(jsonPath("$.accuracy.precision.value").doesNotExist());
    }
}
