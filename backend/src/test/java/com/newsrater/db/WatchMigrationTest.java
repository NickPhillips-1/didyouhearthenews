package com.newsrater.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestTestBox;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class WatchMigrationTest {

    @Test
    void watchSchemaIsGone() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        Integer schemas = jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.SCHEMATA
                WHERE SCHEMA_NAME = 'WATCH'
                """, Integer.class);
        assertThat(schemas).isZero();
    }
}
