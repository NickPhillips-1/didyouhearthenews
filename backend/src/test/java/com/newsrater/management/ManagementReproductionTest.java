package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.config.FeatureFlags;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
 * The calculation bugs from the Management audit, checked through the HTTP API so the same file
 * runs against the parent commit. Each test states the number the administrator should see.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:management-repro;DB_CLOSE_DELAY=-1",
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
class ManagementReproductionTest {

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
        flags.setCluster(false);
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    /**
     * Audit (a): 2,576 rejections of held articles over 343 automatic decisions read as 751%.
     * Rejecting a held article is a review answer, not a correction of the algorithm.
     */
    @Test
    void rejectingHeldArticlesInBulkCorrectsNoStory() throws Exception {
        Map<String, List<String>> groups = heldGroups(6, 4);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'CREATE'")).isEqualTo(6);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'REVIEW'")).isEqualTo(24);
        assertThat(groups).hasSize(6);

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        flags.setManagementWrites(true);
        mvc.perform(post("/api/cluster/review/all").session(admin)).andExpect(status().isNoContent());
        flags.setManagementWrites(false);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_audit WHERE action = 'REJECT'")).isEqualTo(24);

        mvc.perform(get("/api/management/series").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.manualCorrectionRate").value(0.0));

        flags.setCluster(true);
        mvc.perform(get("/api/cluster/watch").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corrections").value(0))
                .andExpect(jsonPath("$.decisions").value(6))
                .andExpect(jsonPath("$.correctionRate").value(0.0));
    }

    /** Audit (a), the new definition: distinct reviewed stories that needed a correction over reviewed stories. */
    @Test
    void storiesCorrectedCountsDistinctReviewedStories() throws Exception {
        heldGroups(6, 4);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        flags.setManagementWrites(true);
        mvc.perform(post("/api/cluster/review/all").session(admin)).andExpect(status().isNoContent());
        flags.setManagementWrites(false);

        mvc.perform(get("/api/management/performance").param("range", "7d").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accuracy.storiesCorrected.numerator").value(0))
                .andExpect(jsonPath("$.accuracy.storiesCorrected.denominator").value(6))
                .andExpect(jsonPath("$.accuracy.storiesCorrected.ratio").value(0.0))
                .andExpect(jsonPath("$.accuracy.correctionActions").value(0));
    }

    /**
     * Audit (b): "50 open clusters containing 248 articles" was the page size and every membership state.
     * The list reports the true total, and a row counts the articles readers see.
     */
    @Test
    void storiesListReportsTheTrueTotalAndPublicArticleCounts() throws Exception {
        Instant start = Instant.parse("2026-12-10T08:00:00Z");
        for (int i = 0; i < 60; i++) {
            long story = fixtures.manualStory("Pasted story " + i, start.plus(Duration.ofMinutes(i)));
            fixtures.publicArticle(story, "https://paste.example/" + i, "paste.example", null, "Pasted story " + i);
        }
        heldGroups(1, 3);
        Long held = jdbc.queryForObject(
                "SELECT MIN(membership_key) FROM cluster.fact_membership WHERE state = 'PENDING'", Long.class);
        assertThat(reviews.reject(held, "admin@example.test")).isTrue();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode first = read(mvc.perform(get("/api/management/stories").param("size", "25").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(first.get("total").asLong()).isEqualTo(61);
        assertThat(first.get("items")).hasSize(25);
        assertThat(first.get("counts").get("all").asLong()).isEqualTo(61);
        assertThat(first.get("counts").get("published").asLong()).isEqualTo(61);
        assertThat(first.get("counts").get("waitingForReview").asLong()).isEqualTo(1);

        JsonNode last = read(mvc.perform(get("/api/management/stories").param("size", "25").param("page", "2")
                        .session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(last.get("items")).hasSize(11);

        JsonNode waiting = read(mvc.perform(get("/api/management/stories").param("filter", "waiting_for_review")
                        .session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(waiting.get("total").asLong()).isEqualTo(1);
        JsonNode row = waiting.get("items").get(0);
        assertThat(row.get("articleCount").asInt()).isEqualTo(1);
        assertThat(row.get("waitingCount").asInt()).isEqualTo(2);
        assertThat(row.get("status").asText()).isEqualTo("PUBLISHED");
    }

    /**
     * Audit (d) and (e): the coverage page listed only stories with a history row, and printed a three-way
     * percent beside a five-way count. Every published story is listed, each bar equals the public bar,
     * and every count sits beside the percent of the same category.
     */
    @Test
    void coverageListsEveryPublishedStoryAndMatchesThePublicBar() throws Exception {
        long left = fixtures.outlet("left.example", "Left Desk", "LEFT");
        long leanLeft = fixtures.outlet("leanleft.example", "Lean Left Desk", "LEAN_LEFT");
        long center = fixtures.outlet("center.example", "Center Desk", "CENTER");
        long right = fixtures.outlet("right.example", "Right Desk", "RIGHT");
        fixtures.proposal("proposed.example", "LEAN_RIGHT", "RIGHT");
        Instant start = Instant.parse("2026-12-10T08:00:00Z");

        Map<String, Long> stories = new HashMap<>();
        long onlyLeanLeft = fixtures.manualStory("Only lean left", start);
        fixtures.publicArticle(onlyLeanLeft, "https://leanleft.example/a", "leanleft.example", leanLeft, "A");
        stories.put("Only lean left", onlyLeanLeft);
        long mixed = fixtures.manualStory("Mixed", start.plusSeconds(60));
        fixtures.publicArticle(mixed, "https://left.example/b", "left.example", left, "B");
        fixtures.publicArticle(mixed, "https://center.example/b", "center.example", center, "B");
        fixtures.publicArticle(mixed, "https://right.example/b", "right.example", right, "B");
        fixtures.publicArticle(mixed, "https://unrated.example/b", "unrated.example", null, "B");
        stories.put("Mixed", mixed);
        long proposed = fixtures.manualStory("Proposal", start.plusSeconds(120));
        fixtures.publicArticle(proposed, "https://proposed.example/c", "proposed.example", null, "C");
        fixtures.publicArticle(proposed, "https://center.example/c", "center.example", center, "C");
        stories.put("Proposal", proposed);
        long unrated = fixtures.manualStory("Unrated", start.plusSeconds(180));
        fixtures.publicArticle(unrated, "https://unrated.example/d", "unrated.example", null, "D");
        stories.put("Unrated", unrated);
        long nested = fixtures.manualStory("Nested", start.plusSeconds(240));
        fixtures.publicArticle(nested, "https://leanleft.example/e1", "leanleft.example", leanLeft, "E");
        fixtures.publicArticle(nested, "https://leanleft.example/e2", "leanleft.example", leanLeft, "E");
        fixtures.publicArticle(nested, "https://left.example/e", "left.example", left, "E");
        stories.put("Nested", nested);
        assertThat(fixtures.count("SELECT COUNT(*) FROM cluster.fact_distribution")).isZero();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode page = read(mvc.perform(get("/api/management/coverage").param("size", "100").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(page.get("total").asLong()).isEqualTo(5);
        assertThat(page.get("items")).hasSize(5);

        for (JsonNode item : page.get("items")) {
            long storyId = item.get("storyId").asLong();
            JsonNode publicStory = read(mvc.perform(get("/api/stories/" + storyId))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(item.get("coverage").get("threeWay")).isEqualTo(publicStory.get("distribution"));
            JsonNode coverage = item.get("coverage");
            assertNested(coverage.get("threeWay"), coverage.get("fiveWay"));
            assertNested(coverage.get("threeWayBySource"), coverage.get("fiveWayBySource"));
        }

        JsonNode leanLeftOnly = row(page, stories.get("Only lean left"));
        assertThat(slice(leanLeftOnly, "LEFT").get("count").asInt()).isZero();
        assertThat(slice(leanLeftOnly, "LEFT").get("pct").asInt()).isZero();
        assertThat(slice(leanLeftOnly, "LEAN_LEFT").get("count").asInt()).isEqualTo(1);
        assertThat(slice(leanLeftOnly, "LEAN_LEFT").get("pct").asInt()).isEqualTo(100);
        assertThat(leanLeftOnly.get("coverage").get("threeWay").get("leftPct").asInt()).isEqualTo(100);
        assertThat(leanLeftOnly.get("coverage").get("state").asText()).isEqualTo("ONE_RATED_SOURCE");

        JsonNode none = row(page, stories.get("Unrated"));
        assertThat(none.get("coverage").get("state").asText()).isEqualTo("NO_RATINGS");
        assertThat(slice(none, "CENTER").get("pct").isNull()).isTrue();
        assertThat(none.get("coverage").get("unratedArticles").asInt()).isEqualTo(1);

        JsonNode proposal = row(page, stories.get("Proposal"));
        assertThat(proposal.get("coverage").get("threeWay").get("right").asInt()).isEqualTo(1);
        assertThat(slice(proposal, "LEAN_RIGHT").get("count").asInt()).isEqualTo(1);

        JsonNode twoSources = row(page, stories.get("Nested"));
        assertThat(twoSources.get("coverage").get("articles").asInt()).isEqualTo(3);
        assertThat(twoSources.get("coverage").get("sources").asInt()).isEqualTo(2);
        assertThat(slice(twoSources, "LEAN_LEFT").get("pct").asInt()
                + slice(twoSources, "LEFT").get("pct").asInt()).isEqualTo(100);

        JsonNode site = page.get("site");
        assertThat(site.get("articles").asInt()).isEqualTo(11);
        assertThat(site.get("unratedArticles").asInt()).isEqualTo(2);
        assertNested(site.get("threeWay"), site.get("fiveWay"));
    }

    private static void assertNested(JsonNode three, JsonNode five) {
        int tracked = three.get("trackedTotal").asInt();
        int leftCount = 0;
        int centerCount = 0;
        int rightCount = 0;
        int leftPct = 0;
        int centerPct = 0;
        int rightPct = 0;
        int sum = 0;
        for (JsonNode slice : five) {
            String lean = slice.get("lean").asText();
            int count = slice.get("count").asInt();
            JsonNode pct = slice.get("pct");
            if (tracked == 0) {
                assertThat(pct.isNull()).as(lean).isTrue();
                continue;
            }
            int value = pct.asInt();
            if (count == 0) {
                assertThat(value).as(lean + " has no articles").isZero();
            }
            sum += value;
            switch (lean) {
                case "LEFT", "LEAN_LEFT" -> {
                    leftCount += count;
                    leftPct += value;
                }
                case "CENTER" -> {
                    centerCount += count;
                    centerPct += value;
                }
                default -> {
                    rightCount += count;
                    rightPct += value;
                }
            }
        }
        if (tracked > 0) {
            assertThat(sum).isEqualTo(100);
            assertThat(leftCount).isEqualTo(three.get("left").asInt());
            assertThat(centerCount).isEqualTo(three.get("center").asInt());
            assertThat(rightCount).isEqualTo(three.get("right").asInt());
            assertThat(leftPct).isEqualTo(three.get("leftPct").asInt());
            assertThat(centerPct).isEqualTo(three.get("centerPct").asInt());
            assertThat(rightPct).isEqualTo(three.get("rightPct").asInt());
        }
    }

    private static JsonNode row(JsonNode page, long storyId) {
        for (JsonNode item : page.get("items")) {
            if (item.get("storyId").asLong() == storyId) {
                return item;
            }
        }
        throw new AssertionError("story " + storyId + " is missing");
    }

    private static JsonNode slice(JsonNode row, String lean) {
        for (JsonNode slice : row.get("coverage").get("fiveWay")) {
            if (lean.equals(slice.get("lean").asText())) {
                return slice;
            }
        }
        throw new AssertionError(lean + " is missing");
    }

    /**
     * Groups with one story-opening core and {@code holds} articles the engine holds for review
     * against that core. Words are unique per group, so no core is held against another.
     */
    private Map<String, List<String>> heldGroups(int count, int holds) {
        fixtures.publisher("test-desk", "Test Desk", "desk.example", true, true);
        Instant published = Instant.now().minus(Duration.ofHours(2));
        Map<String, List<String>> groups = new HashMap<>();
        for (int g = 0; g < count; g++) {
            String w = "zx" + (char) ('a' + g);
            String core = w + "desk passes " + w + "lion " + w + "tiger";
            fixtures.collected("test-desk", "https://desk.example/" + w + "/core", core, published, Instant.now());
            List<String> held = new ArrayList<>();
            for (int j = 0; j < holds; j++) {
                String headline = w + "desk passes " + w + "lion " + w + "wolf" + j;
                fixtures.collected("test-desk", "https://desk.example/" + w + "/held-" + j, headline,
                        published.plusSeconds(60L + j), Instant.now());
                held.add(headline);
            }
            groups.put(core, held);
        }
        pipeline.run();
        return groups;
    }

    private JsonNode read(String body) throws Exception {
        return json.readTree(body);
    }
}
