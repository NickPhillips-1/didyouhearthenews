package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestTestBox;
import java.util.TreeSet;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class OfficeMigrationTest {

    @Test
    void officeTablesExistOutsideThePublicStar() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(tables(jdbc, "OFFICE")).containsExactly("HOLDER");
        assertThat(columns(jdbc, "HOLDER")).contains(
                "HOLDER_ID", "SOURCE", "BODY", "OFFICE", "NAME", "PARTY", "STATE", "DISTRICT",
                "SINCE_LABEL", "IMAGE_URL", "SYNCED_AT");
        assertThat(tables(jdbc, "PUBLIC")).doesNotContain("HOLDER", "CHANGE");
    }

    private static TreeSet<String> tables(JdbcTemplate jdbc, String schema) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE'
                """, String.class, schema));
    }

    private static TreeSet<String> columns(JdbcTemplate jdbc, String table) {
        return new TreeSet<>(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = 'OFFICE' AND TABLE_NAME = ?
                """, String.class, table));
    }
}
