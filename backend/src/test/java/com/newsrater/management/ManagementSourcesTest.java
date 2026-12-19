package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
 * Audit (g): the sources page listed one row per feed, so Axios appeared twice. A news source is a
 * publication; its feeds are technical detail. Publications that look like each other are flagged as
 * possible duplicates and nothing is merged automatically.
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
class ManagementSourcesTest {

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
    void aPublicationWithTwoFeedsIsOneNewsSourceAndTwoWebsitesAreNotADuplicate() throws Exception {
        fixtures.publisher("test-axios", "Axios Test", "axios-test.com", true, true);
        fixtures.feed("test-axios-politics", "test-axios", true, true);
        fixtures.publisher("test-abc", "ABC News Test", "abcnews-test.com", true, true);
        fixtures.website("test-abc", "abc-test.com");
        fixtures.publisher("test-bbc", "BBC Test", "bbc-test.com", true, true);
        fixtures.website("test-bbc", "bbc-test.co.uk");
        index.changed();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        List<JsonNode> ours = testRows(admin, "all");
        assertThat(codes(ours)).containsExactlyInAnyOrder("test-axios", "test-abc", "test-bbc");

        JsonNode axios = row(ours, "test-axios");
        assertThat(axios.get("name").asText()).isEqualTo("Axios Test");
        assertThat(axios.get("feeds").asInt()).as("two feeds, one news source").isEqualTo(2);
        assertThat(axios.get("possibleDuplicates")).isEmpty();

        JsonNode abc = row(ours, "test-abc");
        assertThat(abc.get("websites")).hasSize(2);
        assertThat(abc.get("possibleDuplicates")).as("one publication keeps its two websites").isEmpty();
        assertThat(row(ours, "test-bbc").get("websites")).hasSize(2);
        assertThat(row(ours, "test-bbc").get("possibleDuplicates")).isEmpty();

        JsonNode detail = json.readTree(mvc.perform(get("/api/management/news-sources/test-axios").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(detail.get("feeds")).hasSize(2);
        assertThat(detail.get("source").get("code").asText()).isEqualTo("test-axios");
    }

    @Test
    void twoPublicationsOnOneDomainAreFlaggedAndNeverMerged() throws Exception {
        fixtures.publisher("test-herald", "The Herald Test", "herald-test.com", true, true);
        fixtures.publisher("test-herald-wire", "Herald Wire Test", "news.herald-test.com", true, true);
        index.changed();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        List<JsonNode> ours = testRows(admin, "all");
        assertThat(codes(ours)).as("nothing is merged").containsExactlyInAnyOrder("test-herald", "test-herald-wire");
        assertThat(names(row(ours, "test-herald").get("possibleDuplicates"))).contains("test-herald-wire");
        assertThat(names(row(ours, "test-herald-wire").get("possibleDuplicates"))).contains("test-herald");
    }

    @Test
    void tabsSeparateWaitingAndUnratedPublications() throws Exception {
        fixtures.publisher("test-approved", "Approved Desk", "approved.example", true, true);
        fixtures.outlet("approved.example", "Approved Desk", "CENTER");
        fixtures.publisher("test-waiting", "Waiting Desk", "waiting.example", false, false);
        index.changed();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        assertThat(codes(testRows(admin, "approved"))).containsExactly("test-approved");
        assertThat(codes(testRows(admin, "waiting"))).containsExactly("test-waiting");
        assertThat(codes(testRows(admin, "unrated"))).containsExactly("test-waiting");
        assertThat(row(testRows(admin, "all"), "test-approved").get("lean").asText()).isEqualTo("CENTER");
        assertThat(row(testRows(admin, "all"), "test-waiting").get("lean").isNull()).isTrue();
    }

    @Test
    void anAdministratorCanApproveAWaitingNewsSource() throws Exception {
        fixtures.publisher("test-waiting", "Waiting Desk", "waiting.example", false, false);
        index.changed();
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        mvc.perform(post("/api/management/news-sources/test-waiting/approve").session(admin))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Production changes are off."));

        flags.setManagementWrites(true);
        JsonNode detail = json.readTree(mvc.perform(post("/api/management/news-sources/test-waiting/approve").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(detail.get("source").get("approval").asText()).isEqualTo("APPROVED");
        assertThat(detail.get("source").get("collecting").asBoolean()).isTrue();
        assertThat(codes(testRows(admin, "approved"))).contains("test-waiting");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_source WHERE publisher_code = 'test-waiting' AND is_current = TRUE AND approved = TRUE AND enabled = TRUE",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.ops_source_lease WHERE source_code = 'test-waiting-feed'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void publishedArticlesAreCollectedCopiesAndWebsiteMatchesStaySeparate() throws Exception {
        fixtures.publisher("test-ledger", "Ledger Desk", "ledger.example", true, true);
        Instant at = Instant.parse("2026-12-18T12:00:00Z");
        fixtures.collected("test-ledger", "https://ledger.example/stored", "Stored headline", at, at);
        long story = fixtures.manualStory("Ledger story", at);
        fixtures.publicArticle(story, "https://ledger.example/stored", "ledger.example", null, "Stored headline");
        fixtures.publicArticle(story, "https://ledger.example/pasted", "ledger.example", null, "Pasted headline");
        index.changed();

        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        JsonNode row = row(testRows(admin, "all"), "test-ledger");
        assertThat(row.get("articlesCollected").asLong()).isEqualTo(1);
        assertThat(row.get("articlesPublished").asLong()).isEqualTo(1);
        assertThat(row.get("articlesAttributed").asLong()).isEqualTo(1);
        assertThat(row.get("articlesPublished").asLong()).isLessThanOrEqualTo(row.get("articlesCollected").asLong() + row.get("articlesAttributed").asLong());
    }

    @Test
    void pausingCollectionKeepsArticlesAndDoesNotApproveANewSource() throws Exception {
        fixtures.publisher("test-pause", "Pause Desk", "pause.example", true, true);
        Instant at = Instant.parse("2026-12-18T12:00:00Z");
        fixtures.collected("test-pause", "https://pause.example/one", "One", at, at);
        index.changed();
        flags.setManagementWrites(true);
        flags.setIngest(true);
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");

        JsonNode detail = json.readTree(mvc.perform(post("/api/management/news-sources/test-pause/pause").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(detail.get("source").get("approval").asText()).isEqualTo("APPROVED");
        assertThat(detail.get("source").get("collecting").asBoolean()).isFalse();
        assertThat(detail.get("source").get("health").asText()).isEqualTo("PAUSED");
        assertThat(detail.get("source").get("articlesCollected").asLong()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_article WHERE publisher_code = 'test-pause'", Integer.class)).isEqualTo(1);

        mvc.perform(post("/api/management/news-sources/preview")
                        .contentType("application/json")
                        .content("""
                                {"name":"Loop Desk","website":"http://example.com","feedUrl":"http://example.com/rss","pollIntervalSeconds":900}
                                """)
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.errors[0]").value("NOT_HTTPS"));

        mvc.perform(post("/api/management/news-sources/preview")
                        .contentType("application/json")
                        .content("""
                                {"name":"Loop Desk","website":"https://127.0.0.1","feedUrl":"https://127.0.0.1/rss.xml","pollIntervalSeconds":900}
                                """)
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.errors[0]").value("PRIVATE_ADDRESS"));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE name = 'Loop Desk'", Integer.class)).isZero();
    }

    @Test
    void collectionHistoryStaysEmptyUntilSomethingWasRecorded() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        mvc.perform(get("/api/management/news-sources/history").param("metric", "articles_collected").param("range", "1M").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.unavailable").value("NO_HISTORY"))
                .andExpect(jsonPath("$.points").isEmpty());
    }

    private List<JsonNode> testRows(MockHttpSession admin, String tab) throws Exception {
        JsonNode page = json.readTree(mvc.perform(get("/api/management/news-sources")
                        .param("tab", tab).param("size", "100").session(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(page.get("items").size()).isLessThanOrEqualTo((int) page.get("total").asLong());
        List<JsonNode> rows = new ArrayList<>();
        for (JsonNode item : page.get("items")) {
            if (item.get("code").asText().startsWith("test-")) {
                rows.add(item);
            }
        }
        return rows;
    }

    private static List<String> codes(List<JsonNode> rows) {
        return rows.stream().map(row -> row.get("code").asText()).toList();
    }

    private static List<String> names(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static JsonNode row(List<JsonNode> rows, String code) {
        return rows.stream().filter(row -> code.equals(row.get("code").asText())).findFirst()
                .orElseThrow(() -> new AssertionError(code + " is missing"));
    }
}
