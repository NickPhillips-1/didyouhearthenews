package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.IngestTestBox;
import com.newsrater.model.DateKeys;
import java.sql.Connection;
import java.sql.Statement;
import java.time.temporal.ChronoUnit;
import java.util.TreeSet;
import javax.sql.DataSource;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ReaderStarMigrationTest {

    @Test
    void emptyAndPreloadedFilesBecomeTheSamePublicStar() throws Exception {
        DataSource empty = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(empty);

        DataSource preloaded = IngestTestBox.emptyDatabase();
        try (Connection conn = preloaded.getConnection()) {
            legacyTables(conn);
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        INSERT INTO OUTLETS (ID, BIAS, DOMAIN, NAME) VALUES
                        (7, 'CENTER', 'reuters.com', 'Reuters')
                        """);
                st.execute("""
                        INSERT INTO STORIES (ID, TITLE, SUMMARY, ORIGIN, CREATED_AT) VALUES
                        (8, 'Harbor vote', 'A short briefing', 'MANUAL', TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00')
                        """);
                st.execute("""
                        INSERT INTO ARTICLES (
                            ID, URL, TITLE, EXCERPT, IMAGE_URL, PUBLISHED_AT, OUTLET_ID, STORY_ID,
                            FETCH_STATUS, FETCH_ERROR, DOMAIN)
                        VALUES (
                            11, 'https://www.reuters.com/harbor', 'Harbor vote', 'Lede', NULL,
                            TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 7, 8, 'OK', NULL, 'reuters.com')
                        """);
                st.execute("""
                        INSERT INTO ARTICLES (
                            ID, URL, TITLE, OUTLET_ID, STORY_ID, FETCH_STATUS, DOMAIN)
                        VALUES (
                            12, 'https://blog.example/note', 'Untracked note', NULL, 8, 'FAILED', 'blog.example')
                        """);
            }
        }
        IngestTestBox.migrate(preloaded);

        assertThat(columns(empty, "DIM_OUTLET")).isEqualTo(columns(preloaded, "DIM_OUTLET"));
        assertThat(columns(empty, "DIM_STORY")).isEqualTo(columns(preloaded, "DIM_STORY"));
        assertThat(columns(empty, "DIM_DATE")).isEqualTo(columns(preloaded, "DIM_DATE"));
        assertThat(columns(empty, "FACT_ARTICLE")).isEqualTo(columns(preloaded, "FACT_ARTICLE"));
        assertThat(count(empty, "DIM_DATE")).isEqualTo(count(preloaded, "DIM_DATE"));
        long days = ChronoUnit.DAYS.between(DateKeys.FIRST, DateKeys.LAST) + 1;
        assertThat(count(empty, "DIM_DATE")).isEqualTo(days);
        assertThat(tableExists(empty, "OUTLETS")).isFalse();
        assertThat(tableExists(preloaded, "OUTLETS")).isFalse();
        assertThat(tableExists(preloaded, "STORIES")).isFalse();
        assertThat(tableExists(preloaded, "ARTICLES")).isFalse();
        assertThat(tableExists(empty, "ingest", "DIM_SOURCE")).isTrue();
        assertThat(tableExists(preloaded, "ingest", "DIM_SOURCE")).isTrue();

        JdbcTemplate jdbc = new JdbcTemplate(preloaded);
        assertThat(jdbc.queryForObject("SELECT DOMAIN FROM DIM_OUTLET WHERE OUTLET_KEY = 7", String.class))
                .isEqualTo("reuters.com");
        assertThat(jdbc.queryForObject("SELECT TITLE FROM DIM_STORY WHERE STORY_KEY = 8", String.class))
                .isEqualTo("Harbor vote");
        assertThat(jdbc.queryForObject(
                "SELECT CREATED_DATE_KEY FROM DIM_STORY WHERE STORY_KEY = 8", Integer.class))
                .isEqualTo(20240601);
        assertThat(jdbc.queryForObject(
                "SELECT OUTLET_KEY FROM FACT_ARTICLE WHERE ARTICLE_KEY = 11", Long.class)).isEqualTo(7L);
        assertThat(jdbc.queryForObject(
                "SELECT OUTLET_KEY FROM FACT_ARTICLE WHERE ARTICLE_KEY = 12", Long.class)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT DOMAIN FROM FACT_ARTICLE WHERE ARTICLE_KEY = 12", String.class)).isEqualTo("blog.example");
        jdbc.update("INSERT INTO DIM_OUTLET (DOMAIN, NAME, BIAS) VALUES ('extra.example', 'Extra', 'CENTER')");
        Long next = jdbc.queryForObject("SELECT MAX(OUTLET_KEY) FROM DIM_OUTLET", Long.class);
        assertThat(next).isEqualTo(8L);
    }

    @Test
    void nullStoryIdLeavesTheOldTables() throws Exception {
        DataSource ds = IngestTestBox.emptyDatabase();
        try (Connection conn = ds.getConnection()) {
            legacyTables(conn);
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        INSERT INTO ARTICLES (ID, URL, STORY_ID, FETCH_STATUS, DOMAIN)
                        VALUES (1, 'https://example.com/a', NULL, 'OK', 'example.com')
                        """);
            }
        }
        assertThatThrownBy(() -> IngestTestBox.migrate(ds)).isInstanceOf(FlywayException.class);
        assertThat(tableExists(ds, "OUTLETS")).isTrue();
        assertThat(tableExists(ds, "STORIES")).isTrue();
        assertThat(tableExists(ds, "ARTICLES")).isTrue();
        assertThat(tableExists(ds, "DIM_OUTLET")).isFalse();
        assertThat(tableExists(ds, "FACT_ARTICLE")).isFalse();
    }

    private static void legacyTables(Connection conn) throws Exception {
        try (Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE OUTLETS (
                        ID BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                        BIAS ENUM('CENTER', 'LEAN_LEFT', 'LEAN_RIGHT', 'LEFT', 'RIGHT', 'UNTRACKED') NOT NULL,
                        DOMAIN CHARACTER VARYING(255) NOT NULL,
                        FACTUALITY CHARACTER VARYING(255),
                        NAME CHARACTER VARYING(255) NOT NULL,
                        OWNERSHIP CHARACTER VARYING(255),
                        RSS_URL CHARACTER VARYING(255),
                        UNIQUE (DOMAIN)
                    )
                    """);
            st.execute("""
                    CREATE TABLE STORIES (
                        ID BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                        CREATED_AT TIMESTAMP(6) WITH TIME ZONE NOT NULL,
                        ORIGIN ENUM('CLUSTERED', 'MANUAL') NOT NULL,
                        SUMMARY CHARACTER VARYING(4000),
                        TITLE CHARACTER VARYING(255) NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE ARTICLES (
                        ID BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                        DOMAIN CHARACTER VARYING(255) NOT NULL,
                        EXCERPT CHARACTER VARYING(2000),
                        FETCH_ERROR CHARACTER VARYING(255),
                        FETCH_STATUS ENUM('FAILED', 'OK') NOT NULL,
                        PUBLISHED_AT TIMESTAMP(6) WITH TIME ZONE,
                        TITLE CHARACTER VARYING(255),
                        URL CHARACTER VARYING(2000) NOT NULL,
                        OUTLET_ID BIGINT,
                        STORY_ID BIGINT,
                        IMAGE_URL CHARACTER VARYING(2000)
                    )
                    """);
        }
    }

    private static TreeSet<String> columns(DataSource ds, String table) {
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        return new TreeSet<>(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = ?
                ORDER BY COLUMN_NAME
                """, String.class, table));
    }

    private static long count(DataSource ds, String table) {
        return new JdbcTemplate(ds).queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private static boolean tableExists(DataSource ds, String table) {
        return tableExists(ds, "PUBLIC", table);
    }

    private static boolean tableExists(DataSource ds, String schema, String table) {
        Integer count = new JdbcTemplate(ds).queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE UPPER(TABLE_SCHEMA) = ? AND UPPER(TABLE_NAME) = ?
                """, Integer.class, schema.toUpperCase(), table.toUpperCase());
        return count != null && count > 0;
    }
}
