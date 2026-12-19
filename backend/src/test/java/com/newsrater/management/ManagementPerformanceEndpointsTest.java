package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * The Algorithm performance endpoints on an empty database: who may read them, what an administrator
 * sees before any measurement exists, and the promise that no response ever carries NaN, Infinity, or
 * a percentage with nothing behind it.
 *
 * <p>Read-only mode is on throughout. Answering a review pair and changing the daily pair count are
 * monitoring data, so they stay available; nothing on these paths changes the website.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:performance-endpoints;DB_CLOSE_DELAY=-1",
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
class ManagementPerformanceEndpointsTest {

    private static final String[] READ_PATHS = {
            "/api/management/performance",
            "/api/management/performance?range=24h",
            "/api/management/performance/metrics/articles_collected/points?at=2026-12-17T00:00:00Z&bucket=DAY",
            "/api/management/performance/versions",
            "/api/management/evaluation/today",
            "/api/management/evaluation/settings"
    };

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        new ManagementFixtures(jdbc).clean();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anonymousIsAskedToSignInAndAReaderIsRefused() throws Exception {
        for (String path : READ_PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/management/evaluation/pairs/1/label")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"SAME\"}"))
                .andExpect(status().isUnauthorized());

        MockHttpSession reader = ManagementFixtures.signup(mvc, "reader@example.test");
        for (String path : READ_PATHS) {
            mvc.perform(get(path).session(reader))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Administrators only."));
        }
        mvc.perform(post("/api/management/evaluation/pairs/1/label").session(reader)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"SAME\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/management/evaluation/settings").session(reader)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dailyPairs\":15}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anAdministratorReadsEveryMeasurementAndNoneIsInvented() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        String body = mvc.perform(get("/api/management/performance").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bucket").value("DAY"))
                .andExpect(jsonPath("$.status").value("MORE_DATA_NEEDED"))
                .andExpect(jsonPath("$.historyStartsAt").doesNotExist())
                .andExpect(jsonPath("$.incoming").isArray())
                .andExpect(jsonPath("$.grouping").isArray())
                .andExpect(jsonPath("$.alerts").isEmpty())
                // This process registered its own version at startup, so the chart has one marker.
                .andExpect(jsonPath("$.markers.length()").value(1))
                .andExpect(jsonPath("$.markers[0].versionId").isNotEmpty())
                // The three measurements this application cannot make say so instead of showing a number.
                .andExpect(jsonPath("$.incoming[?(@.code == 'article_length')].available").value(false))
                .andExpect(jsonPath("$.incoming[?(@.code == 'article_length')].unavailableReason")
                        .value("NOT_COLLECTED"))
                .andExpect(jsonPath("$.incoming[?(@.code == 'topic_mix')].unavailableReason").value("NO_TOPICS"))
                .andExpect(jsonPath("$.incoming[?(@.code == 'embedding_distribution')].unavailableReason")
                        .value("HASHING_EMBEDDER"))
                .andExpect(jsonPath("$.grouping[?(@.code == 'decision_confidence')].unavailableReason")
                        .value("NO_CONFIDENCE"))
                // With no reviews, accuracy is null rather than zero.
                .andExpect(jsonPath("$.accuracy.dataset").value("ROLLING"))
                .andExpect(jsonPath("$.accuracy.completedReviews").value(0))
                .andExpect(jsonPath("$.accuracy.precision.value").doesNotExist())
                .andExpect(jsonPath("$.accuracy.precision.enoughData").value(false))
                .andExpect(jsonPath("$.accuracy.precision.minimum").value(30))
                .andExpect(jsonPath("$.accuracy.storiesCorrected.ratio").doesNotExist())
                .andExpect(jsonPath("$.accuracy.storiesCorrected.denominator").value(0))
                // A fresh database has no 28-day baseline, so the comparison says so instead of calling it stable.
                .andExpect(jsonPath("$.baseline.method").value("ROLLING"))
                .andExpect(jsonPath("$.baseline.complete").value(false))
                .andExpect(jsonPath("$.baseline.requestedDays").value(28))
                .andExpect(jsonPath("$.baseline.measuredDays").value(0))
                .andExpect(jsonPath("$.sizeBins").isEmpty())
                .andExpect(jsonPath("$.accuracyMetrics").isArray())
                .andExpect(jsonPath("$.algorithmVersion").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("NaN").doesNotContain("Infinity");
    }

    @Test
    void anEmptyChartPointListsNoStoriesInsteadOfUnrelatedOnes() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(get("/api/management/performance/metrics/single_article_share/points")
                        .param("at", "2026-12-17T00:00:00Z").param("bucket", "DAY").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metricCode").value("single_article_share"))
                .andExpect(jsonPath("$.value").doesNotExist())
                .andExpect(jsonPath("$.stories").isEmpty())
                .andExpect(jsonPath("$.totalStories").value(0));
        mvc.perform(get("/api/management/performance/metrics/not_a_measurement/points")
                        .param("at", "2026-12-17T00:00:00Z").session(admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void theRangePickerAcceptsOnlyTheRangesThePageOffers() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        for (String range : new String[] {"24h", "7d", "30d", "90d", "all"}) {
            mvc.perform(get("/api/management/performance").param("range", range).session(admin))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/management/performance").param("baseline", "previous").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline.method").value("PREVIOUS"))
                .andExpect(jsonPath("$.baseline.complete").value(false));
        mvc.perform(get("/api/management/performance").param("baseline", "benchmark").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline.method").value("BENCHMARK"))
                .andExpect(jsonPath("$.baseline.complete").value(false))
                .andExpect(jsonPath("$.accuracy.dataset").value("BENCHMARK"));
        mvc.perform(get("/api/management/performance").param("baseline", "forever").session(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/management/performance").param("range", "custom")
                        .param("from", "2026-12-10T00:00:00Z").param("to", "2026-12-17T00:00:00Z").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-12-10T00:00:00Z"));
        mvc.perform(get("/api/management/performance").param("range", "custom").session(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/management/performance").param("range", "custom")
                        .param("from", "2026-06-01T00:00:00Z").param("to", "2026-12-17T00:00:00Z").session(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/management/performance").param("range", "forever").session(admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theDailyReviewAsksForArticlesBeforeItCanAskForAnswers() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(get("/api/management/evaluation/today").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DATA"))
                .andExpect(jsonPath("$.pairs").isEmpty())
                .andExpect(jsonPath("$.answered").value(0))
                .andExpect(jsonPath("$.target").value(20))
                .andExpect(jsonPath("$.matched").value(0))
                .andExpect(jsonPath("$.skipped").value(0));
        mvc.perform(post("/api/management/evaluation/pairs/999/label").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"SAME\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAdministratorChangesTheDailyPairCountWhileReadOnlyModeIsOn() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(get("/api/management/evaluation/settings").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyPairs").value(20))
                .andExpect(jsonPath("$.minimumDailyPairs").value(10))
                .andExpect(jsonPath("$.maximumDailyPairs").value(20))
                .andExpect(jsonPath("$.minimumReviews").value(30))
                .andExpect(jsonPath("$.benchmarkSize").value(200))
                .andExpect(jsonPath("$.benchmarkPairs").value(0))
                .andExpect(jsonPath("$.benchmarkFrozenAt").doesNotExist());
        mvc.perform(put("/api/management/evaluation/settings").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dailyPairs\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyPairs").value(20));
        mvc.perform(get("/api/management/evaluation/settings").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyPairs").value(20));
        for (String outside : new String[] {"9", "21", "0"}) {
            mvc.perform(put("/api/management/evaluation/settings").session(admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"dailyPairs\":" + outside + "}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void theVersionListStartsWhenTheRegistryFirstRanAndComparingAnUnknownVersionIsNotFound() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        // The registry runs at startup, so this process's own version is the whole history.
        mvc.perform(get("/api/management/performance/versions").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].versionId").isNotEmpty())
                .andExpect(jsonPath("$[0].engineVersion").value("object-rule-3"))
                .andExpect(jsonPath("$[0].embedderVersion").value("hashing-v1"))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].backfilled").value(false))
                .andExpect(jsonPath("$[0].thresholds").isNotEmpty())
                .andExpect(jsonPath("$[0].changedFromPrevious").isEmpty())
                .andExpect(jsonPath("$[0].benchmarkPrecision.enoughData").value(false));
        mvc.perform(get("/api/management/performance/versions/compare")
                        .param("first", "object-rule-0").param("second", "object-rule-9").session(admin))
                .andExpect(status().isNotFound());
    }
}
