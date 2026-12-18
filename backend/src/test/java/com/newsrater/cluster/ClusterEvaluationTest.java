package com.newsrater.cluster;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.model.DateKeys;
import com.newsrater.service.StoryService;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:clusterwork;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "server.port=0"
})
class ClusterEvaluationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClusterPipeline pipeline;

    @Autowired
    private ClusterEngine engine;

    @Autowired
    private ClusterStore store;

    @Autowired
    private ClusterReviewService reviews;

    @Autowired
    private StoryService stories;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM cluster.fact_membership");
        jdbc.update("DELETE FROM cluster.fact_briefing");
        jdbc.update("DELETE FROM cluster.fact_audit");
        jdbc.update("DELETE FROM cluster.fact_posting");
        jdbc.update("DELETE FROM cluster.fact_feature");
        jdbc.update("DELETE FROM cluster.fact_run");
        jdbc.update("DELETE FROM cluster.fact_lesson");
        jdbc.update("DELETE FROM cluster.dim_event");
        jdbc.update("DELETE FROM PUBLIC.fact_article");
        jdbc.update("DELETE FROM PUBLIC.dim_story");
        jdbc.update("DELETE FROM ingest.fact_article WHERE publisher_code LIKE 'cluster-%'");
        jdbc.update("DELETE FROM ingest.dim_article WHERE publisher_code LIKE 'cluster-%'");
        jdbc.update("DELETE FROM ingest.dim_source WHERE publisher_code LIKE 'cluster-%'");
        jdbc.update("DELETE FROM ingest.dim_publisher_domain WHERE publisher_code LIKE 'cluster-%'");
        jdbc.update("DELETE FROM ingest.dim_publisher WHERE publisher_code LIKE 'cluster-%'");
    }

    @Test
    void clusteredStoryKeepsTheFeedPhotoAndFillsOneThatArrivesLater() {
        Instant published = Instant.parse("2026-12-12T15:00:00Z");
        grant("photo-desk", "Photo Desk", "https://photo.example/bridge");
        long bridge = insertArticle(
                "photo-desk", "https://photo.example/bridge", "Harbor bridge reopens after the storm", published);
        long seal = insertArticle(
                "photo-desk", "https://photo.example/seal", "City council adopts a new official seal", published);
        long library = insertArticle(
                "photo-desk", "https://photo.example/library", "Library fund moves into a new building", published);
        jdbc.update("UPDATE ingest.fact_article SET image_url = ? WHERE article_key = ?",
                "https://cdn.example/bridge.jpg", bridge);
        jdbc.update("UPDATE ingest.fact_article SET image_url = ? WHERE article_key = ?",
                "https://cdn.example/logo.png", seal);

        pipeline.run();

        assertThat(publicImage("https://photo.example/bridge")).isEqualTo("https://cdn.example/bridge.jpg");
        assertThat(publicImage("https://photo.example/seal")).isNull();
        assertThat(publicImage("https://photo.example/library")).isNull();

        jdbc.update("UPDATE ingest.fact_article SET image_url = ? WHERE article_key = ?",
                "https://cdn.example/library.jpg", library);
        pipeline.run();

        assertThat(publicImage("https://photo.example/library")).isEqualTo("https://cdn.example/library.jpg");
        assertThat(publicImage("https://photo.example/seal")).isNull();
    }

    @Test
    void labeledFixtureAssignsTheSameObjectAndRefusesADifferentOne() throws Exception {
        List<Item> items = items();
        Map<String, Long> keys = new HashMap<>();
        for (Item item : items) {
            grant(item.publisherCode(), item.publisherName(), item.url());
            keys.put(item.id(), insertArticle(item.publisherCode(), item.url(), item.headline(), Instant.parse(item.publishedAt())));
        }
        long started = System.nanoTime();
        pipeline.run();
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        assertThat(elapsed).isLessThan(2_000L);

        Map<String, Outcome> outcomes = outcomes(keys);
        Map<String, Item> byId = new HashMap<>();
        items.forEach(item -> byId.put(item.id(), item));

        int incorrectMerges = 0;
        int assignPairs = 0;
        int recalled = 0;
        int expectedAssign = 0;
        int pending = 0;
        List<String> approvedIds = new ArrayList<>();
        for (Item item : items) {
            Outcome outcome = outcomes.get(item.id());
            assertThat(outcome).as(item.id()).isNotNull();
            if ("PENDING".equals(outcome.state())) {
                pending++;
            }
            if ("core".equals(item.expect())) {
                assertThat(outcome.state()).isEqualTo("APPROVED");
                assertThat(outcome.coreArticleKey()).isEqualTo(keys.get(item.id()));
            }
            if ("assign".equals(item.expect())) {
                expectedAssign++;
                Item core = coreOf(items, item.group());
                Outcome coreOutcome = outcomes.get(core.id());
                if ("APPROVED".equals(outcome.state()) && outcome.eventKey().equals(coreOutcome.eventKey())) {
                    recalled++;
                }
            }
            if (item.candidateOf() != null) {
                assertThat(outcome.eventKey())
                        .as(item.id())
                        .isEqualTo(outcomes.get(item.candidateOf()).eventKey());
            }
            if ("apart".equals(item.expect())) {
                assertThat(outcome.state()).isNotEqualTo("APPROVED");
            }
            if ("conflict".equals(item.expect())) {
                assertThat(outcome.state()).isEqualTo("PENDING");
                assertThat(outcome.veto()).isEqualTo("PLACE");
            }
            if ("hold".equals(item.expect())) {
                assertThat(outcome.state()).isIn("PENDING", "APPROVED");
            }
            if ("APPROVED".equals(outcome.state()) && outcome.duplicateOf() == null) {
                approvedIds.add(item.id());
            }
        }
        for (int i = 0; i < approvedIds.size(); i++) {
            for (int j = i + 1; j < approvedIds.size(); j++) {
                Outcome left = outcomes.get(approvedIds.get(i));
                Outcome right = outcomes.get(approvedIds.get(j));
                if (!left.eventKey().equals(right.eventKey())) {
                    continue;
                }
                assignPairs++;
                if (!byId.get(approvedIds.get(i)).group().equals(byId.get(approvedIds.get(j)).group())) {
                    incorrectMerges++;
                }
            }
        }
        double precision = assignPairs == 0 ? 1 : (double) (assignPairs - incorrectMerges) / assignPairs;
        double recall = expectedAssign == 0 ? 1 : (double) recalled / expectedAssign;
        double purity = purity(items, outcomes);
        int splits = expectedAssign - recalled;
        double reviewShare = (double) pending / items.size();
        assertThat(incorrectMerges).isZero();
        assertThat(precision).isEqualTo(1);
        assertThat(recall).isEqualTo(1);
        assertThat(purity).isEqualTo(1);
        assertThat(splits).isZero();
        assertThat(reviewShare).isBetween(0.0, 1.0);
        assertThat(pending).isPositive();

        Outcome japan = outcomes.get("quake-japan");
        assertThat(japan.state()).isEqualTo("APPROVED");
        assertThat(japan.veto()).isNull();
        Outcome title = outcomes.get("aviation-title");
        assertThat(title.duplicateOf()).isNotNull();
        assertThat(urls("https://www.foxnews.com/cluster/aviation-title")).isZero();
        assertThat(urls("https://www.npr.org/cluster/aviation")).isZero();

        String overview = text("""
                SELECT s.summary FROM PUBLIC.dim_story s
                JOIN cluster.dim_event e ON e.story_key = s.story_key
                WHERE e.event_key = ?
                """, outcomes.get("aviation-core").eventKey());
        assertThat(overview).doesNotContain("social");
        assertThat(overview).contains("NPR");
        assertThat(overview).contains("https://www.npr.org/cluster/aviation");
        assertThat(overview).isNotEqualTo("Senate passes the aviation safety bill");
        String mapOverview = text("""
                SELECT s.summary FROM PUBLIC.dim_story s
                JOIN cluster.dim_event e ON e.story_key = s.story_key
                WHERE e.event_key = ?
                """, outcomes.get("scotus-map").eventKey());
        assertThat(mapOverview).doesNotContain("vaccine");

        Integer features = jdbc.queryForObject("SELECT COUNT(*) FROM cluster.fact_feature", Integer.class);
        Integer hashes = jdbc.queryForObject("SELECT COUNT(DISTINCT content_hash) FROM cluster.fact_feature", Integer.class);
        Integer cacheHits = jdbc.queryForObject(
                "SELECT cache_hits FROM cluster.fact_run ORDER BY run_key FETCH FIRST 1 ROW ONLY", Integer.class);
        assertThat(features - hashes).isEqualTo(cacheHits);
        assertThat(jdbc.queryForObject(
                "SELECT elapsed_ms FROM cluster.fact_run ORDER BY run_key FETCH FIRST 1 ROW ONLY", Long.class))
                .isLessThan(2_000L);

        int events = count("cluster.dim_event");
        pipeline.run();
        assertThat(count("cluster.dim_event")).isEqualTo(events);
        assertThat(jdbc.queryForObject("""
                SELECT created FROM cluster.fact_run ORDER BY run_key DESC FETCH FIRST 1 ROW ONLY
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT articles_seen FROM cluster.fact_run ORDER BY run_key DESC FETCH FIRST 1 ROW ONLY
                """, Integer.class)).isZero();
    }

    @Test
    void nullUrlIsUnpublishableAndALongHeadlineIsStoredWhole() {
        grant("cluster-reuters", "Reuters", "https://www.reuters.com/cluster/seed");
        insertArticle("cluster-reuters", null, "Missing canonical url", Instant.parse("2026-03-03T12:00:00Z"));
        String headline = "xylophone ".repeat(30).trim();
        assertThat(headline).hasSizeGreaterThan(255);
        long key = insertArticle("cluster-reuters", "https://www.reuters.com/cluster/long", headline,
                Instant.parse("2026-03-03T13:00:00Z"));
        pipeline.run();
        assertThat(text("SELECT state FROM cluster.fact_membership m JOIN ingest.dim_article a ON a.article_key = m.article_key WHERE a.canonical_url IS NULL"))
                .isEqualTo("UNPUBLISHABLE");
        assertThat(text("SELECT title FROM PUBLIC.dim_story WHERE title LIKE 'xylophone%'")).isEqualTo(headline);
        assertThat(text("SELECT title FROM PUBLIC.fact_article WHERE url = 'https://www.reuters.com/cluster/long'"))
                .isEqualTo(headline);
        assertThat(key).isPositive();
    }

    @Test
    void reviewAllRejectsPendingHoldsAndLeavesTheStory() {
        grant("cluster-reuters", "Reuters", "https://www.reuters.com/cluster/aviation");
        grant("cluster-politico", "Politico", "https://www.politico.com/cluster/social");
        insertArticle("cluster-reuters", "https://www.reuters.com/cluster/aviation-all",
                "Senate passes the aviation safety bill", Instant.parse("2026-03-01T12:00:00Z"));
        insertArticle("cluster-politico", "https://www.politico.com/cluster/social-all",
                "Senate passes a social-media bill", Instant.parse("2026-03-01T17:00:00Z"));
        pipeline.run();
        assertThat(reviews.queue()).hasSize(1);
        assertThat(reviews.rejectAll("local")).isEqualTo(1);
        assertThat(reviews.queue()).isEmpty();
        assertThat(text("""
                SELECT m.state FROM cluster.fact_membership m
                JOIN ingest.fact_article f ON f.article_key = m.article_key
                WHERE f.headline = 'Senate passes a social-media bill'
                """)).isEqualTo("REJECTED");
        assertThat(countWhere("PUBLIC.dim_story", "title = 'Senate passes the aviation safety bill'")).isEqualTo(1);
        assertThat(countWhere("PUBLIC.fact_article", "title = 'Senate passes a social-media bill'")).isZero();
    }

    @Test
    void aCountryNameAloneDoesNotWaitForReview() {
        grant("cluster-examiner", "Washington Examiner", "https://www.washingtonexaminer.com/cluster/vance");
        grant("cluster-times", "The New York Times", "https://www.nytimes.com/cluster/nvidia-china");
        insertArticle("cluster-times", "https://www.nytimes.com/cluster/nvidia-china",
                "The Nvidia scandal and AI are disrupting Trump's detente with China",
                Instant.parse("2026-03-02T12:00:00Z"));
        insertArticle("cluster-examiner", "https://www.washingtonexaminer.com/cluster/vance",
                "Vance accuses Rand Paul of doing the bidding of communist China",
                Instant.parse("2026-03-02T18:00:00Z"));
        pipeline.run();
        assertThat(reviews.queue()).isEmpty();
        assertThat(count("cluster.dim_event")).isEqualTo(2);
        assertThat(text("""
                SELECT m.state FROM cluster.fact_membership m
                JOIN ingest.fact_article f ON f.article_key = m.article_key
                WHERE f.headline LIKE 'Vance accuses%'
                """)).isEqualTo("APPROVED");
    }

    @Test
    void aWeakHoldAlreadyWaitingOpensItsOwnStory() {
        grant("cluster-examiner", "Washington Examiner", "https://www.washingtonexaminer.com/cluster/vance-held");
        grant("cluster-times", "The New York Times", "https://www.nytimes.com/cluster/nvidia-held");
        insertArticle("cluster-times", "https://www.nytimes.com/cluster/nvidia-held",
                "The Nvidia scandal and AI are disrupting Trump's detente with China",
                Instant.parse("2026-03-02T12:00:00Z"));
        pipeline.run();
        long nvidia = jdbc.queryForObject("""
                SELECT event_key FROM cluster.dim_event
                WHERE core_headline LIKE 'The Nvidia scandal%'
                """, Long.class);
        long vance = insertArticle("cluster-examiner", "https://www.washingtonexaminer.com/cluster/vance-held",
                "Vance accuses Rand Paul of doing the bidding of communist China",
                Instant.parse("2026-03-02T18:00:00Z"));
        HeadlineFeatures features = engine.analyze("Vance accuses Rand Paul of doing the bidding of communist China");
        store.insertFeature(vance, features.withVector(engine.embed(features.normalized())),
                "cluster-examiner", Instant.parse("2026-03-02T18:00:00Z"));
        store.insertMembership(vance, nvidia, "PENDING", ClusterScores.zeros(), "DIFFERENT_OBJECT",
                "cluster", null, List.of("china"));
        pipeline.run();
        assertThat(reviews.queue()).isEmpty();
        assertThat(text("SELECT state FROM cluster.fact_membership WHERE article_key = " + vance))
                .isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject(
                "SELECT event_key FROM cluster.fact_membership WHERE article_key = ?", Long.class, vance))
                .isNotEqualTo(nvidia);
    }

    @Test
    void ghanaFashionAndNvidiaDoNotShareOnePublicStory() {
        String fashion = "How Ghanaian designer Kwame Adusei is shaping luxury fashion";
        String nvidia = "Ex. FBI Dir.: Nvidia is 'way too big to be this ignorant to national security'";
        grant("cluster-vogue", "Vogue", "https://www.vogue.com/cluster/ghana-fashion");
        grant("cluster-foxnews", "Fox News", "https://www.foxnews.com/cluster/nvidia-security");
        insertArticle(
                "cluster-vogue",
                "https://www.vogue.com/cluster/ghana-fashion",
                fashion,
                Instant.parse("2026-03-02T10:00:00Z"));
        insertArticle(
                "cluster-foxnews",
                "https://www.foxnews.com/cluster/nvidia-security",
                nvidia,
                Instant.parse("2026-03-02T16:00:00Z"));
        pipeline.run();
        reviews.queue().stream()
                .filter(item -> nvidia.equals(item.headline()))
                .findFirst()
                .ifPresent(item -> assertThat(reviews.approve(item.membershipId(), "local")).isTrue());
        Integer shared = jdbc.queryForObject("""
                SELECT COUNT(*) FROM PUBLIC.dim_story s
                WHERE EXISTS (
                    SELECT 1 FROM PUBLIC.fact_article a
                    WHERE a.story_key = s.story_key AND a.title = ?
                ) AND EXISTS (
                    SELECT 1 FROM PUBLIC.fact_article a
                    WHERE a.story_key = s.story_key AND a.title = ?
                )
                """, Integer.class, fashion, nvidia);
        assertThat(shared).isZero();
    }

    @Test
    void vanceRealityDoesNotAbsorbUnrelatedHeadlines() {
        String vance = "JD Vance faces an uncomfortable new reality ahead of 2028";
        List<String> unrelated = List.of(
                "China tested a new space weapon, Pentagon says",
                "Spanish voters reflect on their choices ahead of elections",
                "EXCLUSIVE: Christian convert faces possible execution in Egypt as US lawmakers demand his freedom",
                "Hegseth Faces a Battle Over His Budget Request as Political Reality Shifts",
                "Democrats’ 2028 Presidential Primary Has a Wild-Card State",
                "Rep. Ro Khanna says Vance personally called Nvidia’s board to push for Huang’s reinstatement");
        grant("cluster-cnn", "CNN", "https://www.cnn.com/cluster/vance-reality");
        Instant start = Instant.parse("2026-03-02T10:00:00Z");
        insertArticle("cluster-cnn", "https://www.cnn.com/cluster/vance-reality", vance, start);
        for (int i = 0; i < unrelated.size(); i++) {
            insertArticle(
                    "cluster-cnn",
                    "https://www.cnn.com/cluster/vance-unrelated-" + i,
                    unrelated.get(i),
                    start.plusSeconds(3600L * (i + 1)));
        }
        pipeline.run();
        reviews.queue().stream()
                .filter(item -> unrelated.contains(item.headline()))
                .forEach(item -> assertThat(reviews.approve(item.membershipId(), "local")).isTrue());
        for (String other : unrelated) {
            Integer shared = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM PUBLIC.dim_story s
                    WHERE EXISTS (
                        SELECT 1 FROM PUBLIC.fact_article a
                        WHERE a.story_key = s.story_key AND a.title = ?
                    ) AND EXISTS (
                        SELECT 1 FROM PUBLIC.fact_article a
                        WHERE a.story_key = s.story_key AND a.title = ?
                    )
                    """, Integer.class, vance, other);
            assertThat(shared).as(other).isZero();
        }
    }

    @Test
    void purgeAndRejectRemoveThePublicStoryAndMergeKeepsTheCore() {
        grant("cluster-reuters", "Reuters", "https://www.reuters.com/cluster/purge");
        grant("cluster-ap", "Associated Press", "https://apnews.com/cluster/merge");
        long purgeKey = insertArticle("cluster-reuters", "https://www.reuters.com/cluster/purge",
                "Purple starfish census begins", Instant.parse("2026-03-04T12:00:00Z"));
        insertArticle("cluster-reuters", "https://www.reuters.com/cluster/reject",
                "Orange lantern festival opens", Instant.parse("2026-03-04T13:00:00Z"));
        insertArticle("cluster-ap", "https://apnews.com/cluster/merge-a",
                "Copper kettle auction downtown", Instant.parse("2026-03-04T14:00:00Z"));
        insertArticle("cluster-ap", "https://apnews.com/cluster/merge-b",
                "Marble statue quietly displayed", Instant.parse("2026-03-04T15:00:00Z"));
        pipeline.run();

        jdbc.update("UPDATE ingest.fact_article SET headline = NULL WHERE article_key = ?", purgeKey);
        pipeline.run();
        assertThat(countWhere("PUBLIC.dim_story", "title = 'Purple starfish census begins'")).isZero();

        Long rejectId = jdbc.queryForObject("""
                SELECT m.membership_key FROM cluster.fact_membership m
                JOIN cluster.fact_feature f ON f.article_key = m.article_key
                WHERE f.headline = 'Orange lantern festival opens'
                """, Long.class);
        assertThat(reviews.reject(rejectId, "local")).isTrue();
        assertThat(countWhere("PUBLIC.dim_story", "title = 'Orange lantern festival opens'")).isZero();
        assertThat(stories.list()).noneMatch(story -> "Orange lantern festival opens".equals(story.title()));

        List<Long> events = jdbc.queryForList("""
                SELECT event_key FROM cluster.dim_event
                WHERE core_headline IN ('Copper kettle auction downtown', 'Marble statue quietly displayed')
                ORDER BY core_headline
                """, Long.class);
        assertThat(events).hasSize(2);
        long survivor = events.get(0);
        long absorbed = events.get(1);
        long core = jdbc.queryForObject(
                "SELECT core_article_key FROM cluster.dim_event WHERE event_key = ?", Long.class, survivor);
        assertThat(reviews.merge(survivor, absorbed, "local")).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT core_article_key FROM cluster.dim_event WHERE event_key = ?", Long.class, survivor))
                .isEqualTo(core);
    }

    private static Item coreOf(List<Item> items, String group) {
        return items.stream().filter(item -> item.group().equals(group) && "core".equals(item.expect())).findFirst().orElseThrow();
    }

    private static double purity(List<Item> items, Map<String, Outcome> outcomes) {
        Map<Long, Map<String, Integer>> clusters = new HashMap<>();
        for (Item item : items) {
            Outcome outcome = outcomes.get(item.id());
            if (!"APPROVED".equals(outcome.state()) || outcome.duplicateOf() != null) {
                continue;
            }
            clusters.computeIfAbsent(outcome.eventKey(), ignored -> new HashMap<>())
                    .merge(item.group(), 1, Integer::sum);
        }
        if (clusters.isEmpty()) {
            return 1;
        }
        double total = 0;
        for (Map<String, Integer> groups : clusters.values()) {
            int size = groups.values().stream().mapToInt(Integer::intValue).sum();
            int majority = groups.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            total += (double) majority / size;
        }
        return total / clusters.size();
    }

    private Map<String, Outcome> outcomes(Map<String, Long> keys) {
        Map<Long, String> ids = new HashMap<>();
        keys.forEach((id, key) -> ids.put(key, id));
        Map<String, Outcome> outcomes = new HashMap<>();
        jdbc.query("""
                SELECT m.article_key, m.state, m.veto, m.duplicate_of, m.event_key, e.core_article_key
                FROM cluster.fact_membership m
                LEFT JOIN cluster.dim_event e ON e.event_key = m.event_key
                """, rs -> {
            long articleKey = rs.getLong("article_key");
            String id = ids.get(articleKey);
            if (id == null) {
                return;
            }
            long duplicate = rs.getLong("duplicate_of");
            Long duplicateOf = rs.wasNull() ? null : duplicate;
            long event = rs.getLong("event_key");
            Long eventKey = rs.wasNull() ? null : event;
            long core = rs.getLong("core_article_key");
            Long coreKey = rs.wasNull() ? null : core;
            outcomes.put(id, new Outcome(rs.getString("state"), rs.getString("veto"), duplicateOf, eventKey, coreKey));
        });
        return outcomes;
    }

    private List<Item> items() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        List<Item> items = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                ClusterEvaluationTest.class.getResourceAsStream("/cluster/events.jsonl"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    items.add(mapper.readValue(line, Item.class));
                }
            }
        }
        return items;
    }

    private void grant(String code, String name, String url) {
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE",
                Integer.class, code);
        if (existing != null && existing > 0) {
            return;
        }
        Instant now = Instant.parse("2026-03-01T00:00:00Z");
        jdbc.update("""
                INSERT INTO ingest.dim_publisher (
                    publisher_code, name, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, code, name, ts(now), ts(now), ts(now));
        String host = url == null ? "example.com" : host(url);
        jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, 'test', 'test', 1)
                """, code, host, ts(now), ts(now));
        jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, endpoint, approved, reviewed_at, enabled, is_current,
                    valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, 'FIXTURE', 'classpath:cluster/events.jsonl', TRUE, ?, TRUE, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, code, code, ts(now), ts(now), ts(now), ts(now));
    }

    private long insertArticle(String publisher, String url, String headline, Instant published) {
        Instant now = Instant.now();
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_article (
                        publisher_code, canonical_url, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES (?, ?, ?, ?, 'test', 'test', 1)
                    """, new String[] {"article_key"});
            ps.setString(1, publisher);
            ps.setString(2, url);
            ps.setObject(3, OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
            ps.setObject(4, OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
            return ps;
        }, keys);
        long articleKey = keys.getKey().longValue();
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'test', 'test', 1)
                """,
                articleKey, publisher, headline, ts(published), DateKeys.toKey(published), ts(now), ts(now));
        return articleKey;
    }

    private String publicImage(String url) {
        return jdbc.query("""
                SELECT image_url FROM PUBLIC.fact_article WHERE url = ?
                """, rs -> rs.next() ? rs.getString("image_url") : null, url);
    }

    private int urls(String url) {
        return countWhere("PUBLIC.fact_article", "url = '" + url + "'");
    }

    private int count(String table) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private int countWhere(String table, String where) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + where, Integer.class);
        return count == null ? 0 : count;
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private static String host(String url) {
        String host = url.replaceFirst("^https?://", "").replaceFirst("/.*", "");
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    public record Item(
            String id,
            String group,
            String expect,
            String candidateOf,
            String headline,
            String publisherCode,
            String publisherName,
            String url,
            String publishedAt) {
    }

    private record Outcome(String state, String veto, Long duplicateOf, Long eventKey, Long coreArticleKey) {
    }
}
