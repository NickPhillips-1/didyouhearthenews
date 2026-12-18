package com.newsrater.management;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

/**
 * {@code cluster.fact_admin_action} rows for Management changes. {@code undo_data} holds what undo needs
 * as {@code key=value} pairs; values are URL-encoded so a headline may contain any character.
 */
@Component
public class ChangeLog {

    private final JdbcTemplate jdbc;

    public ChangeLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(Entry entry) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO cluster.fact_admin_action (
                        administrator, action, occurred_at, previous_value, updated_value, reason,
                        article_keys, story_keys, event_keys, reversible, origin, undo_data, undo_of)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, new String[] {"action_key"});
            ps.setString(1, entry.actor());
            ps.setString(2, entry.kind());
            ps.setObject(3, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            ps.setString(4, cap(entry.previous()));
            ps.setString(5, cap(entry.updated()));
            ps.setString(6, cap(entry.reason() == null ? "" : entry.reason()));
            ps.setString(7, join(entry.articleKeys()));
            ps.setString(8, join(entry.storyKeys()));
            ps.setString(9, join(entry.eventKeys()));
            ps.setBoolean(10, entry.reversible());
            ps.setString(11, entry.origin());
            ps.setString(12, cap(encode(entry.undo())));
            if (entry.undoOf() == null) {
                ps.setNull(13, Types.BIGINT);
            } else {
                ps.setLong(13, entry.undoOf());
            }
            return ps;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }

    public Row load(long actionKey) {
        List<Row> rows = jdbc.query("""
                SELECT action_key, administrator, action, previous_value, updated_value, reason, article_keys,
                       story_keys, event_keys, reversible, reversed_at, origin, undo_data
                FROM cluster.fact_admin_action WHERE action_key = ?
                """, (rs, row) -> new Row(
                rs.getLong("action_key"),
                rs.getString("administrator"),
                rs.getString("action"),
                rs.getString("previous_value"),
                rs.getString("updated_value"),
                rs.getString("article_keys"),
                rs.getString("story_keys"),
                rs.getString("event_keys"),
                rs.getBoolean("reversible"),
                rs.getObject("reversed_at") != null,
                rs.getString("origin"),
                decode(rs.getString("undo_data"))), actionKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void markReversed(long actionKey) {
        jdbc.update("UPDATE cluster.fact_admin_action SET reversed_at = ? WHERE action_key = ? AND reversed_at IS NULL",
                Rates.ts(Instant.now()), actionKey);
    }

    static String encode(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        StringBuilder encoded = new StringBuilder();
        values.forEach((key, value) -> {
            if (!encoded.isEmpty()) {
                encoded.append(';');
            }
            encoded.append(key).append('=')
                    .append(value == null ? "" : URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return encoded.toString();
    }

    static Map<String, String> decode(String raw) {
        Map<String, String> values = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return values;
        }
        for (String part : raw.split(";")) {
            int equals = part.indexOf('=');
            if (equals > 0) {
                String value = part.substring(equals + 1);
                values.put(part.substring(0, equals),
                        value.isEmpty() ? null : URLDecoder.decode(value, StandardCharsets.UTF_8));
            }
        }
        return values;
    }

    private static String join(List<Long> keys) {
        if (keys == null || keys.isEmpty()) {
            return null;
        }
        return String.join(",", keys.stream().filter(java.util.Objects::nonNull).map(String::valueOf).toList());
    }

    private static String cap(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 4000 ? value : value.substring(0, 4000);
    }

    public record Entry(
            String actor,
            String kind,
            String previous,
            String updated,
            String reason,
            List<Long> articleKeys,
            List<Long> storyKeys,
            List<Long> eventKeys,
            boolean reversible,
            String origin,
            Map<String, String> undo,
            Long undoOf) {
    }

    public record Row(
            long actionKey,
            String actor,
            String kind,
            String previous,
            String updated,
            String articleKeys,
            String storyKeys,
            String eventKeys,
            boolean reversible,
            boolean reversed,
            String origin,
            Map<String, String> undo) {
    }
}
