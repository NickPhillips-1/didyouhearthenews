package com.newsrater.service;

import com.newsrater.model.Article;
import com.newsrater.model.Story;
import com.newsrater.repository.StoryRepository;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Drops briefings and articles tied to Axios-style city desks ({@code /local/} URLs),
 * and removes matching ingest and cluster rows so ingest cannot republish them.
 */
@Component
public class LocalDeskPurge {

    private static final Logger log = LoggerFactory.getLogger(LocalDeskPurge.class);

    private final StoryRepository stories;
    private final JdbcTemplate jdbc;

    public LocalDeskPurge(StoryRepository stories, JdbcTemplate jdbc) {
        this.stories = stories;
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(21)
    @Transactional
    public void remove() {
        List<Story> dropStories = new ArrayList<>();
        int looseArticles = 0;
        for (Story story : stories.findAll()) {
            List<Article> drop = story.getArticles().stream()
                    .filter(article -> LocalDesk.excludedUrl(article.getUrl()))
                    .toList();
            if (drop.isEmpty()) {
                continue;
            }
            looseArticles += drop.size();
            story.getArticles().removeAll(drop);
            if (story.getOrigin() == Story.Origin.CLUSTERED && story.getArticles().isEmpty()) {
                dropStories.add(story);
            }
        }
        int storyArticles = 0;
        for (Story story : dropStories) {
            storyArticles += story.getArticles().size();
            if (story.getId() != null) {
                jdbc.update("UPDATE cluster.dim_event SET story_key = NULL WHERE story_key = ?", story.getId());
            }
            stories.delete(story);
        }

        List<Long> ingestKeys = jdbc.queryForList("""
                SELECT article_key FROM ingest.dim_article
                WHERE LOWER(canonical_url) LIKE '%/local/%'
                """, Long.class);
        int clusterRows = ingestKeys.isEmpty() ? 0 : purgeIngestAndCluster(ingestKeys);

        if (dropStories.isEmpty() && looseArticles == 0 && clusterRows == 0) {
            return;
        }
        log.info("local-desk.removed stories={} publicArticles={} ingestKeys={} clusterTouches={}",
                dropStories.size(), storyArticles + looseArticles, ingestKeys.size(), clusterRows);
    }

    private int purgeIngestAndCluster(List<Long> ingestKeys) {
        int touched = 0;
        for (List<Long> chunk : chunks(ingestKeys, 200)) {
            String in = placeholders(chunk.size());
            Object[] args = chunk.toArray();
            touched += jdbc.update(
                    "DELETE FROM cluster.fact_correction WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM cluster.fact_lesson WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM cluster.fact_trace WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM cluster.fact_feature WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM cluster.fact_membership WHERE article_key IN (" + in + ")", args);
            List<Long> localEvents = jdbc.queryForList(
                    "SELECT event_key FROM cluster.dim_event WHERE core_article_key IN (" + in + ")",
                    Long.class,
                    args);
            if (!localEvents.isEmpty()) {
                String eventIn = placeholders(localEvents.size());
                Object[] eventArgs = localEvents.toArray();
                touched += jdbc.update(
                        "DELETE FROM cluster.fact_membership WHERE event_key IN (" + eventIn + ")", eventArgs);
            }
        }
        touched += purgeOrphanClusterEvents();
        for (List<Long> chunk : chunks(ingestKeys, 200)) {
            String in = placeholders(chunk.size());
            Object[] args = chunk.toArray();
            touched += jdbc.update(
                    "DELETE FROM ingest.bridge_article_source WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM ingest.fact_article WHERE article_key IN (" + in + ")", args);
            touched += jdbc.update("DELETE FROM ingest.dim_article WHERE article_key IN (" + in + ")", args);
        }
        return touched;
    }

    private int purgeOrphanClusterEvents() {
        List<Long> events = jdbc.queryForList("""
                SELECT event_key FROM cluster.dim_event e
                WHERE NOT EXISTS (
                    SELECT 1 FROM cluster.fact_membership m WHERE m.event_key = e.event_key
                )
                """, Long.class);
        if (events.isEmpty()) {
            return 0;
        }
        int touched = 0;
        for (List<Long> chunk : chunks(events, 200)) {
            String eventIn = placeholders(chunk.size());
            Object[] eventArgs = chunk.toArray();
            touched += jdbc.update(
                    "DELETE FROM cluster.fact_correction WHERE subject_event_key IN (" + eventIn + ")", eventArgs);
            touched += jdbc.update(
                    "DELETE FROM cluster.fact_correction WHERE from_event_key IN (" + eventIn + ")", eventArgs);
            touched += jdbc.update(
                    "DELETE FROM cluster.fact_correction WHERE to_event_key IN (" + eventIn + ")", eventArgs);
            touched += jdbc.update("DELETE FROM cluster.fact_briefing WHERE event_key IN (" + eventIn + ")",
                    eventArgs);
            touched += jdbc.update("DELETE FROM cluster.fact_posting WHERE event_key IN (" + eventIn + ")",
                    eventArgs);
            touched += jdbc.update("DELETE FROM cluster.dim_event WHERE event_key IN (" + eventIn + ")", eventArgs);
        }
        return touched;
    }

    private static List<List<Long>> chunks(List<Long> keys, int size) {
        List<List<Long>> out = new ArrayList<>();
        for (int i = 0; i < keys.size(); i += size) {
            out.add(keys.subList(i, Math.min(i + size, keys.size())));
        }
        return out;
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }
}