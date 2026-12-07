package com.newsrater.watch;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;

/** JDBC for schema {@code watch}. Hibernate does not map these tables. */
@Component
public class WatchStore {

    private final JdbcTemplate jdbc;

    public WatchStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Insert or replace by video id. Clips that fall out of a short feed stay. */
    public void upsert(List<ParsedClip> clips) {
        for (ParsedClip clip : clips) {
            jdbc.update("""
                    MERGE INTO watch.clip (video_id, series_code, title, watch_url, image_url, published_at)
                    KEY (video_id)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    clip.videoId(),
                    clip.seriesCode(),
                    clip.title(),
                    clip.watchUrl(),
                    clip.imageUrl(),
                    ts(clip.publishedAt()));
        }
    }

    /**
     * Insert the seed clip only when that series has no row yet.
     * A later poll must not be overwritten by the checked-in shelf.
     */
    public int seedMissing(List<ParsedClip> clips) {
        int inserted = 0;
        for (ParsedClip clip : clips) {
            Integer existing = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM watch.clip WHERE series_code = ?",
                    Integer.class,
                    clip.seriesCode());
            if (existing != null && existing > 0) {
                continue;
            }
            inserted += jdbc.update("""
                    INSERT INTO watch.clip (video_id, series_code, title, watch_url, image_url, published_at)
                    SELECT ?, ?, ?, ?, ?, ?
                    WHERE NOT EXISTS (SELECT 1 FROM watch.clip WHERE series_code = ?)
                    """,
                    clip.videoId(),
                    clip.seriesCode(),
                    clip.title(),
                    clip.watchUrl(),
                    clip.imageUrl(),
                    ts(clip.publishedAt()),
                    clip.seriesCode());
        }
        return inserted;
    }

    /** The newest {@code perSeries} clips of each series, newest first across the shelf. */
    public List<ParsedClip> shelf(int perSeries) {
        return jdbc.query("""
                SELECT video_id, series_code, title, watch_url, image_url, published_at
                FROM (
                    SELECT video_id, series_code, title, watch_url, image_url, published_at,
                           ROW_NUMBER() OVER (
                               PARTITION BY series_code
                               ORDER BY published_at DESC NULLS LAST, video_id
                           ) AS rn
                    FROM watch.clip
                ) ranked
                WHERE rn <= ?
                ORDER BY published_at DESC NULLS LAST, series_code, video_id
                """, this::clip, perSeries);
    }

    private ParsedClip clip(ResultSet rs, int row) throws SQLException {
        return new ParsedClip(
                rs.getString("video_id"),
                rs.getString("series_code"),
                rs.getString("title"),
                rs.getString("watch_url"),
                rs.getString("image_url"),
                instant(rs, "published_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static SqlParameterValue ts(Instant instant) {
        OffsetDateTime value = instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, value);
    }
}
