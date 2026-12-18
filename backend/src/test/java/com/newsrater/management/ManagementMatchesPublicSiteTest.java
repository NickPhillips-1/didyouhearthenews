package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.config.FeatureFlags;
import java.time.Instant;
import java.util.ArrayList;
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
 * Management reads the same rows readers read, so its numbers have to equal the public ones for the
 * same data: the same stories, the same article counts, and the same coverage bar including the lean
 * proposals the public bar uses. A hidden story leaves the website and stays visible to the
 * administrator as HIDDEN.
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
class ManagementMatchesPublicSiteTest {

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
        flags.setManagementWrites(false);
        SecurityContextHolder.clearContext();
    }

    @Test
    void everyPublishedStoryHasThePublicArticleCountAndThePublicCoverageBar() throws Exception {
        seed();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        JsonNode publicList = read(get("/api/stories"), null);
        JsonNode managed = read(get("/api/management/stories")
                .param("filter", "published").param("size", "100"), admin);
        assertThat(managed.get("total").asLong()).isEqualTo(publicList.size());

        JsonNode coverage = read(get("/api/management/coverage").param("size", "100"), admin);
        assertThat(coverage.get("total").asLong()).isEqualTo(publicList.size());

        int articles = 0;
        for (JsonNode summary : publicList) {
            long id = summary.get("id").asLong();
            articles += summary.get("articleCount").asInt();
            JsonNode row = byStory(managed.get("items"), id);
            assertThat(row.get("articleCount").asInt()).as("story " + id).isEqualTo(summary.get("articleCount").asInt());
            assertThat(row.get("coverage")).as("story " + id).isEqualTo(summary.get("distribution"));

            JsonNode detail = read(get("/api/management/stories/s" + id), admin);
            assertThat(detail.get("publicStory").get("id").asLong()).isEqualTo(id);
            assertThat(detail.get("coverage").get("threeWay")).isEqualTo(summary.get("distribution"));
            assertThat(byStory(coverage.get("items"), id).get("coverage").get("threeWay"))
                    .isEqualTo(summary.get("distribution"));
        }
        assertThat(coverage.get("site").get("articles").asInt()).isEqualTo(articles);
    }

    @Test
    void aHiddenStoryLeavesTheWebsiteAndStaysVisibleToTheAdministrator() throws Exception {
        seed();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        long hidden = read(get("/api/stories"), null).get(0).get("id").asLong();
        flags.setManagementWrites(true);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/management/changes")
                        .session(admin)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"HIDE_STORY\",\"storyRef\":\"s" + hidden
                                + "\",\"reason\":\"duplicate of another story\"}"))
                .andExpect(status().isOk());
        flags.setManagementWrites(false);

        for (JsonNode summary : read(get("/api/stories"), null)) {
            assertThat(summary.get("id").asLong()).isNotEqualTo(hidden);
        }
        mvc.perform(get("/api/stories/" + hidden)).andExpect(status().isNotFound());
        for (JsonNode hit : read(get("/api/stories/index"), null)) {
            assertThat(hit.get("id").asLong()).isNotEqualTo(hidden);
        }

        JsonNode managed = read(get("/api/management/stories")
                .param("filter", "hidden").param("size", "100"), admin);
        assertThat(managed.get("total").asLong()).isEqualTo(1);
        assertThat(managed.get("items").get(0).get("storyId").asLong()).isEqualTo(hidden);
        assertThat(managed.get("items").get(0).get("status").asText()).isEqualTo("HIDDEN");

        JsonNode site = read(get("/api/management/dashboard"), admin).get("site");
        assertThat(site.get("hiddenStories").asLong()).isEqualTo(1);
        assertThat(site.get("publishedStories").asLong()).isEqualTo(read(get("/api/stories"), null).size());
    }

    /** Two rated websites, one unrated, and one that only a lean proposal rates. */
    private void seed() {
        long left = fixtures.outlet("left.example", "Left Desk", "LEFT");
        long center = fixtures.outlet("center.example", "Center Desk", "CENTER");
        fixtures.proposal("proposed.example", "LEAN_RIGHT", "RIGHT");
        Instant start = Instant.parse("2026-12-10T08:00:00Z");

        long mixed = fixtures.manualStory("Mixed", start);
        fixtures.publicArticle(mixed, "https://left.example/a", "left.example", left, "A");
        fixtures.publicArticle(mixed, "https://center.example/a", "center.example", center, "A");
        fixtures.publicArticle(mixed, "https://unrated.example/a", "unrated.example", null, "A");

        long proposed = fixtures.manualStory("Proposal", start.plusSeconds(60));
        fixtures.publicArticle(proposed, "https://proposed.example/b", "proposed.example", null, "B");
        fixtures.publicArticle(proposed, "https://center.example/b", "center.example", center, "B");

        long single = fixtures.manualStory("Single", start.plusSeconds(120));
        fixtures.publicArticle(single, "https://unrated.example/c", "unrated.example", null, "C");
    }

    private static JsonNode byStory(JsonNode items, long storyId) {
        List<Long> seen = new ArrayList<>();
        for (JsonNode item : items) {
            if (item.get("storyId").asLong() == storyId) {
                return item;
            }
            seen.add(item.get("storyId").asLong());
        }
        throw new AssertionError("story " + storyId + " is missing, saw " + seen);
    }

    private JsonNode read(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                          MockHttpSession session) throws Exception {
        if (session != null) {
            request = request.session(session);
        }
        return json.readTree(mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }
}
