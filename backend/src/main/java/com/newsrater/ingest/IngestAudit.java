package com.newsrater.ingest;

import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

/** Append-only fact_row_audit. The hash is stored. The plaintext is not. */
final class IngestAudit {

    private final JdbcTemplate jdbc;

    IngestAudit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void write(String table, Long rowKey, String action, String field, String plaintext,
               Instant now, Long runKey, String sourceCode) {
        jdbc.update("""
                INSERT INTO ingest.fact_row_audit (
                    table_name, row_key, action, field_name, value_hash, occurred_at, actor, run_key, source_code)
                VALUES (?, ?, ?, ?, ?, ?, 'ingest', ?, ?)
                """,
                table, rowKey, action, field, ContentHash.sha256(plaintext), SqlTime.ts(now), runKey, sourceCode);
    }
}
