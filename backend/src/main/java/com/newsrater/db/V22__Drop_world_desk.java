package com.newsrater.db;

import com.newsrater.service.LifeDesk;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Clears saved World follows and drops reader briefings (and articles) filed
 * under World or other retired desks. Uses the same headline rule as {@link LifeDesk}.
 */
public class V22__Drop_world_desk extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        purge(context.getConnection());
    }

    static void purge(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM reader_interest WHERE topic_id = 'world'")) {
            ps.executeUpdate();
        }

        Map<Long, StoryRow> stories = loadStories(conn);
        List<Long> dropStories = new ArrayList<>();
        for (Map.Entry<Long, StoryRow> entry : stories.entrySet()) {
            if (LifeDesk.excluded(entry.getValue().title())) {
                dropStories.add(entry.getKey());
            }
        }

        for (Map.Entry<Long, StoryRow> entry : stories.entrySet()) {
            long storyKey = entry.getKey();
            if (dropStories.contains(storyKey)) {
                continue;
            }
            StoryRow story = entry.getValue();
            deleteExcludedArticles(conn, storyKey);
            if ("CLUSTERED".equals(story.origin()) && countArticles(conn, storyKey) == 0) {
                dropStories.add(storyKey);
            }
        }

        for (long storyKey : dropStories) {
            detachClusterStory(conn, storyKey);
            deleteArticlesForStory(conn, storyKey);
            deleteStory(conn, storyKey);
        }
    }

    private static Map<Long, StoryRow> loadStories(Connection conn) throws SQLException {
        Map<Long, StoryRow> stories = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("SELECT story_key, title, origin FROM dim_story")) {
            while (rs.next()) {
                stories.put(rs.getLong(1), new StoryRow(rs.getString(2), rs.getString(3)));
            }
        }
        return stories;
    }

    private static void deleteExcludedArticles(Connection conn, long storyKey) throws SQLException {
        List<Long> drop = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT article_key, title FROM fact_article WHERE story_key = ?")) {
            ps.setLong(1, storyKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (LifeDesk.excluded(rs.getString(2))) {
                        drop.add(rs.getLong(1));
                    }
                }
            }
        }
        for (long articleKey : drop) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM fact_article WHERE article_key = ?")) {
                ps.setLong(1, articleKey);
                ps.executeUpdate();
            }
        }
    }

    private static int countArticles(Connection conn, long storyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM fact_article WHERE story_key = ?")) {
            ps.setLong(1, storyKey);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static void detachClusterStory(Connection conn, long storyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE cluster.dim_event SET story_key = NULL WHERE story_key = ?")) {
            ps.setLong(1, storyKey);
            ps.executeUpdate();
        }
    }

    private static void deleteArticlesForStory(Connection conn, long storyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM fact_article WHERE story_key = ?")) {
            ps.setLong(1, storyKey);
            ps.executeUpdate();
        }
    }

    private static void deleteStory(Connection conn, long storyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM dim_story WHERE story_key = ?")) {
            ps.setLong(1, storyKey);
            ps.executeUpdate();
        }
    }

    private record StoryRow(String title, String origin) {
    }
}