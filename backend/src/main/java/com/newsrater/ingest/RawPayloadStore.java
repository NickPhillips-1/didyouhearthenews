package com.newsrater.ingest;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Retained documents. Empty unless a grant set {@code expires_at}. Committed before apply. */
@Service
public class RawPayloadStore {

    private final JdbcTemplate jdbc;

    public RawPayloadStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public long commit(String sourceCode, long runKey, Long permissionKey, byte[] body, Instant expiresAt,
                       String etag, String lastModified, String archiveUrl) {
        if (expiresAt == null || body == null) {
            return -1;
        }
        Instant now = Instant.now();
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.raw_payload (
                        source_code, permission_key, body, etag, last_modified, archive_url, expires_at,
                        inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ingest', 'ingest', ?, 1)
                    """, new String[]{"raw_payload_key"});
            ps.setString(1, sourceCode);
            if (permissionKey == null) {
                ps.setObject(2, null);
            } else {
                ps.setLong(2, permissionKey);
            }
            ps.setBytes(3, body);
            ps.setString(4, etag);
            ps.setString(5, lastModified);
            ps.setString(6, archiveUrl);
            ps.setObject(7, SqlTime.ts(expiresAt).getValue());
            ps.setObject(8, SqlTime.ts(now).getValue());
            ps.setObject(9, SqlTime.ts(now).getValue());
            ps.setLong(10, runKey);
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new IllegalStateException("raw_payload identity was not returned");
        }
        return key.longValue();
    }

    @Transactional
    public void markApplied(long rawPayloadKey) {
        if (rawPayloadKey < 0) {
            return;
        }
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE ingest.raw_payload
                SET applied_at = ?, updated_at = ?, updated_by = 'ingest', record_version = record_version + 1
                WHERE raw_payload_key = ? AND applied_at IS NULL
                """,
                SqlTime.ts(now), SqlTime.ts(now), rawPayloadKey);
    }

    public List<StoredDocument> unapplied() {
        return jdbc.query("""
                SELECT raw_payload_key, source_code, permission_key, body, etag, last_modified, archive_url
                FROM ingest.raw_payload
                WHERE applied_at IS NULL
                ORDER BY raw_payload_key
                """,
                (rs, n) -> new StoredDocument(
                        rs.getLong("raw_payload_key"),
                        rs.getString("source_code"),
                        rs.getObject("permission_key", Long.class),
                        rs.getBytes("body"),
                        rs.getString("etag"),
                        rs.getString("last_modified"),
                        rs.getString("archive_url")));
    }

    public record StoredDocument(long rawPayloadKey, String sourceCode, Long permissionKey, byte[] body,
                                 String etag, String lastModified, String archiveUrl) {
    }
}
