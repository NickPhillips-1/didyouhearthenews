package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestTestBox;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class HeadlineApostropheMigrationTest {

    @Test
    void storedApostropheEntityBecomesAnApostrophe() throws Exception {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                INSERT INTO dim_story (title, origin, created_at, created_date_key)
                VALUES ('The business of being America&#039;s ally', 'MANUAL',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 20240601)
                """);
        Long storyKey = jdbc.queryForObject("SELECT story_key FROM dim_story", Long.class);
        jdbc.update("""
                INSERT INTO fact_article (url, title, excerpt, story_key, fetch_status, domain)
                VALUES ('https://www.washingtonexaminer.com/politics/ally',
                        'The business of being America&#039;s ally',
                        'The business of being America&#039;s ally',
                        ?, 'OK', 'washingtonexaminer.com')
                """, storyKey);
        jdbc.update("""
                INSERT INTO ingest.dim_article (
                    publisher_code, canonical_url, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('washington-examiner', 'https://www.washingtonexaminer.com/politics/ally',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 'test', 'test', 1)
                """);
        Long articleKey = jdbc.queryForObject("SELECT article_key FROM ingest.dim_article", Long.class);
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'washington-examiner', 'The business of being America&#039;s ally',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00',
                        TIMESTAMP WITH TIME ZONE '2024-06-01 15:00:00+00', 'test', 'test', 1)
                """, articleKey);

        try (Connection conn = dataSource.getConnection()) {
            V9__HeadlineApostrophe.repair(conn);
        }

        String expected = "The business of being America's ally";
        assertThat(jdbc.queryForObject("SELECT title FROM dim_story", String.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT title FROM fact_article", String.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT excerpt FROM fact_article", String.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT headline FROM ingest.fact_article", String.class)).isEqualTo(expected);
    }
}
