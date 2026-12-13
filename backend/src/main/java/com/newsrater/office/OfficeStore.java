package com.newsrater.office;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** JDBC for schema {@code office}. Hibernate does not map these tables. */
@Component
public class OfficeStore {

    private final JdbcTemplate jdbc;

    public OfficeStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ParsedHolder> holders() {
        return jdbc.query("""
                SELECT holder_id, source, body, office, name, party, state, district, since_label, image_url
                FROM office.holder
                ORDER BY CASE body
                    WHEN 'PRESIDENT' THEN 1
                    WHEN 'VICE_PRESIDENT' THEN 2
                    WHEN 'CABINET' THEN 3
                    WHEN 'SUPREME_COURT' THEN 4
                    WHEN 'SENATE' THEN 5
                    ELSE 6
                END, state NULLS LAST, name, holder_id
                """, this::holder);
    }

    public Instant latestSync() {
        return jdbc.query("SELECT MAX(synced_at) AS synced_at FROM office.holder", rs -> {
            if (!rs.next()) {
                return null;
            }
            return instant(rs, "synced_at");
        });
    }

    /** Insert the seed only when the table has no one yet. A later sync is left alone. */
    public int seedIfEmpty(List<ParsedHolder> holders, Instant syncedAt) {
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM office.holder", Integer.class);
        if (existing != null && existing > 0) {
            return 0;
        }
        for (ParsedHolder holder : holders) {
            insertHolder(holder, syncedAt);
        }
        return holders.size();
    }

    /** Replace one source. A short or failed fetch never reaches this method. */
    @Transactional
    public void replace(String source, List<ParsedHolder> next, Instant syncedAt) {
        Map<String, ParsedHolder> incoming = dedupe(next);
        jdbc.update("DELETE FROM office.holder WHERE source = ?", source);
        for (ParsedHolder holder : incoming.values()) {
            insertHolder(holder, syncedAt);
        }
    }

    private static Map<String, ParsedHolder> dedupe(List<ParsedHolder> holders) {
        Map<String, ParsedHolder> unique = new LinkedHashMap<>();
        for (ParsedHolder holder : holders) {
            unique.putIfAbsent(holder.id(), holder);
        }
        return unique;
    }

    private void insertHolder(ParsedHolder holder, Instant syncedAt) {
        jdbc.update("""
                INSERT INTO office.holder (
                    holder_id, source, body, office, name, party, state, district, since_label, image_url, synced_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                holder.id(),
                holder.source(),
                holder.body(),
                holder.office(),
                holder.name(),
                holder.party(),
                holder.state(),
                holder.district(),
                holder.since(),
                holder.imageUrl(),
                ts(syncedAt));
    }

    private ParsedHolder holder(ResultSet rs, int row) throws SQLException {
        return new ParsedHolder(
                rs.getString("holder_id"),
                rs.getString("source"),
                rs.getString("body"),
                rs.getString("office"),
                rs.getString("name"),
                rs.getString("party"),
                rs.getString("state"),
                rs.getString("district"),
                rs.getString("since_label"),
                rs.getString("image_url"));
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
