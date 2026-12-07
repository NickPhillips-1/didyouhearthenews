package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestTestBox;
import java.util.TreeSet;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class WatchMigrationTest {

    @Test
    void watchClipExistsOutsideThePublicStar() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(tables(jdbc, "WATCH")).containsExactly("CLIP");
        assertThat(columns(jdbc)).containsExactlyInAnyOrder(
                "IMAGE_URL", "PUBLISHED_AT", "SERIES_CODE", "TITLE", "VIDEO_ID", "WATCH_URL");
        assertThat(tables(jdbc, "PUBLIC")).doesNotContain("CLIP");
    }

    private static TreeSet<String> tables(JdbcTemplate jdbc, String schema) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE'
                """, String.class, schema));
    }

    private static TreeSet<String> columns(JdbcTemplate jdbc) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = 'WATCH' AND TABLE_NAME = 'CLIP'
                """, String.class));
    }
}
