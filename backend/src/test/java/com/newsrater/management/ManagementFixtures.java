package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.model.DateKeys;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** JDBC seeding for Management tests. Every row is written the way the owning job writes it. */
public final class ManagementFixtures {

    public static final String PASSWORD = "NewsRater123!";

    private final JdbcTemplate jdbc;

    public ManagementFixtures(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Empties the corpus, the cluster schema, the public star, and Management tables. Accounts stay. */
    public void clean() {
        for (String table : new String[] {
                "cluster.fact_config_audit",
                "cluster.fact_ops_incident",
                "cluster.fact_evaluation_label", "cluster.fact_benchmark_result", "cluster.fact_evaluation_pair",
                "cluster.fact_monitor_alert", "cluster.fact_monitor_point", "cluster.fact_job_run",
                "cluster.fact_correction", "cluster.fact_admin_action", "cluster.fact_distribution",
                "cluster.fact_trace", "cluster.fact_membership", "cluster.fact_briefing", "cluster.fact_audit",
                "cluster.fact_posting", "cluster.fact_feature", "cluster.fact_run", "cluster.fact_lesson",
                "cluster.dim_event",
                "PUBLIC.fact_article", "PUBLIC.dim_story", "lean.proposal", "lean.sample_article", "lean.sample",
                "ingest.fact_article_observation", "ingest.bridge_article_source", "ingest.fact_row_audit",
                "ingest.fact_article", "ingest.dim_article"}) {
            if (exists(table)) {
                jdbc.update("DELETE FROM " + table);
            }
        }
        jdbc.update("UPDATE ingest.ops_source_lease SET run_key = NULL");
        jdbc.update("UPDATE ingest.ops_source_checkpoint SET run_key = NULL");
        jdbc.update("DELETE FROM ingest.raw_payload");
        jdbc.update("DELETE FROM ingest.fact_ingestion_run");
        jdbc.update("DELETE FROM PUBLIC.dim_outlet WHERE domain LIKE '%.example'");
        jdbc.update("DELETE FROM ingest.dim_source WHERE publisher_code LIKE 'test-%'");
        jdbc.update("DELETE FROM ingest.dim_publisher_domain WHERE publisher_code LIKE 'test-%'");
        jdbc.update("DELETE FROM ingest.dim_publisher WHERE publisher_code LIKE 'test-%'");
    }

    private boolean exists(String qualified) {
        String[] parts = qualified.split("\\.");
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE UPPER(TABLE_SCHEMA) = UPPER(?) AND UPPER(TABLE_NAME) = UPPER(?)
                """, Integer.class, parts[0], parts[1]);
        return count != null && count > 0;
    }

    /** A current publisher with one website and one feed. Codes start with {@code test-}. */
    public void publisher(String code, String name, String domain, boolean approved, boolean enabled) {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        jdbc.update("""
                INSERT INTO ingest.dim_publisher (
                    publisher_code, name, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, code, name, ts(now), ts(now), ts(now));
        website(code, domain);
        feed(code + "-feed", code, approved, enabled);
    }

    public void website(String publisherCode, String domain) {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, 'test', 'test', 1)
                """, publisherCode, domain, ts(now), ts(now));
    }

    public void feed(String sourceCode, String publisherCode, boolean approved, boolean enabled) {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, endpoint, approved, reviewed_at, enabled, is_current,
                    valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, 'RSS', 'https://feeds.example/rss', ?, ?, ?, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, sourceCode, publisherCode, approved, approved ? ts(now) : ts(null), enabled,
                ts(now), ts(now), ts(now));
    }

    /** One collected article, the way {@code IngestPageWriter} stores a new item. */
    public long collected(String publisherCode, String url, String headline, Instant publishedAt, Instant insertedAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_article (
                        publisher_code, canonical_url, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES (?, ?, ?, ?, 'test', 'test', 1)
                    """, new String[] {"article_key"});
            ps.setString(1, publisherCode);
            ps.setString(2, url);
            ps.setObject(3, OffsetDateTime.ofInstant(insertedAt, ZoneOffset.UTC));
            ps.setObject(4, OffsetDateTime.ofInstant(insertedAt, ZoneOffset.UTC));
            return ps;
        }, keys);
        long articleKey = keys.getKey().longValue();
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'test', 'test', 1)
                """, articleKey, publisherCode, headline, ts(publishedAt), DateKeys.toKey(publishedAt),
                ts(insertedAt), ts(insertedAt));
        return articleKey;
    }

    public long outlet(String domain, String name, String bias) {
        jdbc.update("INSERT INTO PUBLIC.dim_outlet (domain, name, bias) VALUES (?, ?, ?)", domain, name, bias);
        Long key = jdbc.queryForObject("SELECT outlet_key FROM PUBLIC.dim_outlet WHERE domain = ?", Long.class, domain);
        assertThat(key).isNotNull();
        return key;
    }

    /** A pasted story, as {@code StoryService.create} stores it. */
    public long manualStory(String title, Instant createdAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO PUBLIC.dim_story (title, origin, created_at, created_date_key)
                    VALUES (?, 'MANUAL', ?, ?)
                    """, new String[] {"story_key"});
            ps.setString(1, title);
            ps.setObject(2, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
            ps.setInt(3, DateKeys.toKey(createdAt));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    public long publicArticle(long storyKey, String url, String domain, Long outletKey, String title) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO PUBLIC.fact_article (url, title, story_key, fetch_status, domain, outlet_key)
                    VALUES (?, ?, ?, 'OK', ?, ?)
                    """, new String[] {"article_key"});
            ps.setString(1, url);
            ps.setString(2, title);
            ps.setLong(3, storyKey);
            ps.setString(4, domain);
            if (outletKey == null) {
                ps.setNull(5, Types.BIGINT);
            } else {
                ps.setLong(5, outletKey);
            }
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /** A non-abstain lean proposal for an unrated domain. A proposal is not a measurement. */
    public void proposal(String domain, String bias, String side) {
        jdbc.update("""
                INSERT INTO lean.sample (
                    sample_code, domain, publisher_code, window_start, window_end,
                    headline_count, distinct_date_count, eligible, gate_reason,
                    selection_assessed, already_in_seed_catalog, largest_event_share,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, NULL, DATE '2026-11-09', DATE '2026-11-29',
                        0, 0, FALSE, 'empty', FALSE, FALSE, NULL,
                        CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, "code-" + domain, domain);
        Long sampleKey = jdbc.queryForObject("SELECT sample_key FROM lean.sample WHERE domain = ?", Long.class, domain);
        jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence, threshold,
                    evidence, why_text, would_change_my_mind, already_in_seed_catalog,
                    not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'test-model', ?, ?, FALSE, 0.7, NULL, '[]', NULL, NULL, FALSE, TRUE, 'PENDING',
                        CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, sampleKey, bias, side);
    }

    /**
     * {@code count} groups the engine opens, each with {@code holds} later articles it holds for review
     * against that core. Each group shares an action and two subject words. Other words are unique
     * per group, so no core is held against another.
     */
    public void heldGroups(ClusterPipeline pipeline, int count, int holds) {
        publisher("test-desk", "Test Desk", "desk.example", true, true);
        Instant published = Instant.now().minus(java.time.Duration.ofHours(2));
        for (int g = 0; g < count; g++) {
            String w = "zx" + (char) ('a' + g);
            collected("test-desk", "https://desk.example/" + w + "/core",
                    w + "desk passes " + w + "lion " + w + "tiger", published, Instant.now());
            for (int j = 0; j < holds; j++) {
                collected("test-desk", "https://desk.example/" + w + "/held-" + j,
                        w + "desk passes " + w + "lion " + w + "wolf" + j, published.plusSeconds(60L + j),
                        Instant.now());
            }
        }
        pipeline.run();
    }

    public long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    public static MockHttpSession signup(MockMvc mvc, String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andReturn();
        if (result.getResponse().getStatus() == 409 || result.getResponse().getStatus() == 400) {
            result = mvc.perform(post("/api/account/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email":"%s","password":"%s"}
                                    """.formatted(email, PASSWORD)))
                    .andExpect(status().isOk())
                    .andReturn();
        }
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        return session;
    }

    public static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE,
                instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
    }
}
