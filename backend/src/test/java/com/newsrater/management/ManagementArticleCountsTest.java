package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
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
 * Audit (c): "248 articles" counted every membership row, so rejected and held articles were reported
 * as articles on the website. Management keeps the three states apart the way docs/management.md
 * defines them, and never prints a membership count as an article count.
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
class ManagementArticleCountsTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private ClusterReviewService reviews;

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
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    @Test
    void articleCountsSeparatePublicHeldAndRejected() throws Exception {
        fixtures.heldGroups(pipeline, 1, 3);
        Long rejected = jdbc.queryForObject(
                "SELECT MIN(membership_key) FROM cluster.fact_membership WHERE state = 'PENDING'", Long.class);
        assertThat(reviews.reject(rejected, "admin@example.test")).isTrue();
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_membership")).isEqualTo(4);

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode page = read(get("/api/management/stories"), admin);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode row = page.get("items").get(0);
        assertThat(row.get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(row.get("articleCount").asInt()).as("articles readers see").isEqualTo(1);
        assertThat(row.get("waitingCount").asInt()).as("held for review").isEqualTo(2);

        JsonNode detail = read(get("/api/management/stories/" + row.get("ref").asText()), admin);
        Map<String, Integer> states = new HashMap<>();
        for (JsonNode article : detail.get("articles")) {
            states.merge(article.get("state").asText(), 1, Integer::sum);
        }
        assertThat(states).containsEntry("GROUPED", 1).containsEntry("WAITING", 2).containsEntry("REJECTED", 1);
        assertThat(detail.get("coverage").get("articles").asInt()).isEqualTo(1);

        JsonNode site = read(get("/api/management/dashboard"), admin).get("site");
        assertThat(site.get("publishedStories").asLong()).isEqualTo(1);
        assertThat(site.get("publishedArticles").asLong()).as("not the membership count").isEqualTo(1);
        assertThat(site.get("articlesGrouped").asLong()).isEqualTo(1);
        assertThat(site.get("articlesWaitingForReview").asLong()).isEqualTo(2);
        assertThat(site.get("articlesLeftOut").asLong()).isEqualTo(1);
        assertThat(site.get("articlesCollected").asLong()).isEqualTo(4);
        assertThat(site.get("singleArticleStories").asLong()).isEqualTo(1);
        assertThat(site.get("multiArticleStories").asLong()).isZero();
    }

    @Test
    void aStoryWithNoPublicArticleIsNotPublishedAndCountsNoArticles() throws Exception {
        fixtures.publisher("test-waiting", "Waiting Desk", "waiting.example", false, false);
        Instant published = Instant.now().minusSeconds(3600);
        fixtures.collected("test-waiting", "https://waiting.example/a", "zqq alpha zqq beta zqq gamma",
                published, Instant.now());
        pipeline.run();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode page = read(get("/api/management/stories"), admin);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode row = page.get("items").get(0);
        assertThat(row.get("status").asText()).isEqualTo("NOT_PUBLISHED");
        assertThat(row.get("storyId").isNull()).isTrue();

        JsonNode site = read(get("/api/management/dashboard"), admin).get("site");
        assertThat(site.get("publishedStories").asLong()).isZero();
        assertThat(site.get("publishedArticles").asLong()).isZero();
        assertThat(site.get("unpublishedStories").asLong()).isEqualTo(1);
        assertThat(site.get("articlesGrouped").asLong()).isEqualTo(1);
    }

    private JsonNode read(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                          MockHttpSession session) throws Exception {
        return json.readTree(mvc.perform(request.session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }
}
