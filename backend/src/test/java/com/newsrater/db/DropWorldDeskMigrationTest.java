package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestTestBox;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DropWorldDeskMigrationTest {

    @Test
    void clearsWorldFollowsAndDropsWorldHeadlines() throws Exception {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                INSERT INTO reader_account (email, password_hash, onboarding, created_at, admin)
                VALUES ('reader@example.test', 'hash', 'done',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', FALSE)
                """);
        Long accountKey = jdbc.queryForObject("SELECT account_key FROM reader_account", Long.class);
        jdbc.update("INSERT INTO reader_interest (account_key, topic_id) VALUES (?, 'world')", accountKey);
        jdbc.update("INSERT INTO reader_interest (account_key, topic_id) VALUES (?, 'science')", accountKey);
        jdbc.update("""
                INSERT INTO dim_story (title, origin, created_at, created_date_key)
                VALUES ('Ukraine extends the grain corridor deal', 'MANUAL',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 20240601)
                """);
        jdbc.update("""
                INSERT INTO dim_story (title, origin, created_at, created_date_key)
                VALUES ('Senate passes the farm bill', 'MANUAL',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 20240601)
                """);
        Long mixedKey = jdbc.queryForObject(
                "SELECT story_key FROM dim_story WHERE title = 'Senate passes the farm bill'", Long.class);
        jdbc.update("""
                INSERT INTO fact_article (url, title, excerpt, story_key, fetch_status, domain)
                VALUES ('https://example.com/ukraine',
                        'Ukraine extends the grain corridor deal',
                        NULL, ?, 'OK', 'example.com')
                """, mixedKey);

        try (Connection conn = dataSource.getConnection()) {
            V22__Drop_world_desk.purge(conn);
        }

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM reader_interest WHERE topic_id = 'world'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM reader_interest WHERE topic_id = 'science'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dim_story", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT title FROM dim_story", String.class))
                .isEqualTo("Senate passes the farm bill");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fact_article", Integer.class)).isZero();
    }
}