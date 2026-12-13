package com.newsrater.db;

import com.newsrater.ingest.HeadlineText;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Turns a stored {@code &#039;} into an apostrophe on headlines already kept
 * from a feed. New documents are decoded when they are parsed.
 */
public class V9__HeadlineApostrophe extends BaseJavaMigration {

    private static final String[][] COLUMNS = {
            {"ingest.fact_article", "article_key", "headline"},
            {"PUBLIC.fact_article", "article_key", "title"},
            {"PUBLIC.fact_article", "article_key", "excerpt"},
            {"PUBLIC.dim_story", "story_key", "title"},
            {"cluster.fact_feature", "feature_key", "headline"},
            {"cluster.dim_event", "event_key", "core_headline"},
    };

    @Override
    public void migrate(Context context) throws Exception {
        repair(context.getConnection());
    }

    static void repair(Connection conn) throws SQLException {
        for (String[] column : COLUMNS) {
            rewrite(conn, column[0], column[1], column[2]);
        }
    }

    private static void rewrite(Connection conn, String table, String key, String column) throws SQLException {
        String select = "SELECT " + key + ", " + column + " FROM " + table
                + " WHERE " + column + " LIKE '%&%'";
        String update = "UPDATE " + table + " SET " + column + " = ? WHERE " + key + " = ?";
        List<long[]> ids = new ArrayList<>();
        List<String> values = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(select);
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String value = rs.getString(2);
                String plain = HeadlineText.plain(value);
                if (plain != null && !plain.equals(value)) {
                    ids.add(new long[] {rs.getLong(1)});
                    values.add(plain);
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(update)) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setString(1, values.get(i));
                ps.setLong(2, ids.get(i)[0]);
                ps.addBatch();
            }
            if (!ids.isEmpty()) {
                ps.executeBatch();
            }
        }
    }
}
