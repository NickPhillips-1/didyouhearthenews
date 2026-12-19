package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import java.util.List;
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

/**
 * A database with nothing in it answers with zeros, empty lists, and nulls that mean "not available".
 * No endpoint may serialize NaN or Infinity, and accuracy stays null until the evaluation set has
 * enough answers.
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
class ManagementEmptyDataTest {

    private static final List<String> READS = List.of(
            "/api/management/dashboard",
            "/api/management/counts",
            "/api/management/stories",
            "/api/management/coverage",
            "/api/management/news-sources",
            "/api/management/review-items",
            "/api/management/review-history",
            "/api/management/recent-activity",
            "/api/management/recent-activity/summary",
            "/api/management/recent-activity/volume",
            "/api/management/health");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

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
        SecurityContextHolder.clearContext();
    }

    @Test
    void anEmptyDatabaseAnswersWithZerosEmptyListsAndNoNotANumber() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        for (String path : READS) {
            String body = mvc.perform(get(path).session(admin))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).as(path).doesNotContain("NaN").doesNotContain("Infinity");
        }

        JsonNode dashboard = read("/api/management/dashboard", admin);
        JsonNode site = dashboard.get("site");
        assertThat(site.get("publishedStories").asLong()).isZero();
        assertThat(site.get("publishedArticles").asLong()).isZero();
        assertThat(site.get("articlesCollected").asLong()).isZero();
        assertThat(site.get("articlesGrouped").asLong()).isZero();
        assertThat(site.get("articlesWaitingForReview").asLong()).isZero();
        assertThat(site.get("articlesLeftOut").asLong()).isZero();
        assertThat(dashboard.get("readOnly").asBoolean()).isTrue();
        assertThat(dashboard.get("recent").isArray()).isTrue();
        assertThat(dashboard.get("coverage").get("state").asText()).isEqualTo("NO_RATINGS");
        assertThat(dashboard.get("coverage").get("articles").asInt()).isZero();

        JsonNode grouping = dashboard.get("grouping");
        assertThat(grouping.get("completedReviews").asInt()).as("no evaluation data").isZero();
        for (String code : List.of("precision", "recall", "f1")) {
            assertThat(grouping.get(code).get("value").isNull()).as(code).isTrue();
            assertThat(grouping.get(code).get("enoughData").asBoolean()).as(code).isFalse();
            assertThat(grouping.get(code).get("minimum").asInt()).isPositive();
        }
        for (JsonNode metric : grouping.get("metrics")) {
            assertThat(metric.get("current").isNull()).as(metric.get("code").asText()).isTrue();
            assertThat(metric.get("status").asText()).isEqualTo("MORE_DATA_NEEDED");
        }

        JsonNode stories = read("/api/management/stories", admin);
        assertThat(stories.get("total").asLong()).isZero();
        assertThat(stories.get("items")).isEmpty();
        assertThat(stories.get("counts").get("all").asLong()).isZero();

        JsonNode coverage = read("/api/management/coverage", admin);
        assertThat(coverage.get("total").asLong()).isZero();
        assertThat(coverage.get("items")).isEmpty();
        assertThat(coverage.get("site").get("articles").asInt()).isZero();

        JsonNode activity = read("/api/management/recent-activity", admin);
        for (JsonNode item : activity.get("items")) {
            assertThat(item.get("type").isNull()).isFalse();
            assertThat(item.get("category").isNull()).isFalse();
            assertThat(item.get("storyRef").isNull()).as("no story exists").isTrue();
        }

        assertThat(read("/api/management/health", admin).get("processes")).hasSize(8);
        assertThat(read("/api/management/counts", admin).get("waitingForReview").asLong()).isZero();
    }

    @Test
    void aSingleArticleStoryWithNoRatingReportsOneArticleAndNoRatings() throws Exception {
        long story = fixtures.manualStory("Only one", Instant.parse("2026-12-10T08:00:00Z"));
        fixtures.publicArticle(story, "https://unrated.example/a", "unrated.example", null, "Only one");
        index.changed();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        JsonNode row = read("/api/management/stories", admin).get("items").get(0);
        assertThat(row.get("articleCount").asInt()).isEqualTo(1);
        assertThat(row.get("sourceCount").asInt()).isEqualTo(1);

        JsonNode coverage = read("/api/management/coverage", admin).get("items").get(0).get("coverage");
        assertThat(coverage.get("state").asText()).isEqualTo("NO_RATINGS");
        assertThat(coverage.get("unratedArticles").asInt()).isEqualTo(1);
        assertThat(coverage.get("ratedArticles").asInt()).isZero();
        for (JsonNode slice : coverage.get("fiveWay")) {
            assertThat(slice.get("pct").isNull()).as(slice.get("lean").asText()).isTrue();
        }

        JsonNode evidence = read("/api/management/stories/s" + story, admin).get("evidence");
        assertThat(names(evidence.get("reasons"))).containsExactly("SINGLE_ARTICLE");

        JsonNode confidence = read("/api/management/stories/s" + story + "/development?metric=confidence&range=all", admin);
        assertThat(confidence.get("available").asBoolean()).isFalse();
        assertThat(confidence.get("unavailable").asText()).isEqualTo("NO_CONFIDENCE");
        assertThat(confidence.get("series")).isEmpty();
        assertThat(confidence.get("left")).isEmpty();

        JsonNode history = read("/api/management/stories/s" + story + "/development?metric=articles&range=all", admin);
        assertThat(history.get("available").asBoolean()).isFalse();
        assertThat(history.get("unavailable").asText()).isEqualTo("NO_HISTORY");
        assertThat(history.get("series")).isEmpty();

        JsonNode byId = read("/api/management/stories?q=" + story, admin);
        assertThat(byId.get("total").asInt()).isEqualTo(1);
        assertThat(byId.get("items").get(0).get("ref").asText()).isEqualTo("s" + story);
    }

    private JsonNode read(String path, MockHttpSession admin) throws Exception {
        return json.readTree(mvc.perform(get(path).session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static List<String> names(JsonNode array) {
        List<String> values = new java.util.ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
