package com.newsrater.service;

import com.newsrater.model.Article;
import com.newsrater.model.Story;
import com.newsrater.repository.StoryRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Drops briefings and ingest rows filed outside Technology, Economy, Business, Politics, and Media.
 * Saved reader desks that left the catalog are cleared. Clustering will not copy
 * a purged ingest headline back. Billboard, Pitchfork, and Rolling Stone rows leave
 * even when the headline has no music keyword.
 */
@Component
public class CatalogDeskPurge {

    private static final Logger log = LoggerFactory.getLogger(CatalogDeskPurge.class);

    private final StoryRepository stories;
    private final JdbcTemplate jdbc;

    public CatalogDeskPurge(StoryRepository stories, JdbcTemplate jdbc) {
        this.stories = stories;
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(20)
    @Transactional
    public void remove() {
        int followed = jdbc.update("""
                DELETE FROM reader_interest
                WHERE topic_id NOT IN ('technology', 'economy', 'business', 'politics', 'media')
                """);
        List<Story> dropStories = new ArrayList<>();
        int looseArticles = 0;
        for (Story story : stories.findAll()) {
            if (CatalogDesk.excluded(story.getTitle())) {
                dropStories.add(story);
                continue;
            }
            List<Article> drop = story.getArticles().stream()
                    .filter(article -> CatalogDesk.excluded(article.getTitle())
                            || CatalogDesk.musicPublisher(article.getUrl()))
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
        int ingest = purgeOffCatalogIngest();
        if (dropStories.isEmpty() && looseArticles == 0 && followed == 0 && ingest == 0) {
            return;
        }
        log.info("catalog.removed stories={} articles={} ingest={} followed={}",
                dropStories.size(), storyArticles + looseArticles, ingest, followed);
    }

    private int purgeOffCatalogIngest() {
        List<Long> drop = new ArrayList<>();
        jdbc.query("""
                SELECT f.article_key, f.headline, a.canonical_url
                FROM ingest.fact_article f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                """, rs -> {
            if (CatalogDesk.excluded(rs.getString("headline"))
                    || CatalogDesk.musicPublisher(rs.getString("canonical_url"))) {
                drop.add(rs.getLong("article_key"));
            }
        });
        if (drop.isEmpty()) {
            return 0;
        }
        Set<Long> dropSet = new HashSet<>(drop);
        List<Long> dropEvents = new ArrayList<>();
        jdbc.query("SELECT event_key, core_article_key FROM cluster.dim_event", rs -> {
            long eventKey = rs.getLong("event_key");
            long core = rs.getLong("core_article_key");
            if (dropSet.contains(core)) {
                dropEvents.add(eventKey);
            }
        });
        for (long articleKey : drop) {
            jdbc.update("DELETE FROM cluster.fact_lesson WHERE article_key = ?", articleKey);
            jdbc.update("DELETE FROM cluster.fact_membership WHERE article_key = ?", articleKey);
            jdbc.update("DELETE FROM cluster.fact_feature WHERE article_key = ?", articleKey);
            jdbc.update("DELETE FROM cluster.fact_trace WHERE article_key = ?", articleKey);
            jdbc.update("""
                    DELETE FROM cluster.fact_evaluation_label
                    WHERE pair_key IN (
                        SELECT pair_key FROM cluster.fact_evaluation_pair
                        WHERE left_article_key = ? OR right_article_key = ?
                    )
                    """, articleKey, articleKey);
            jdbc.update("""
                    DELETE FROM cluster.fact_benchmark_result
                    WHERE pair_key IN (
                        SELECT pair_key FROM cluster.fact_evaluation_pair
                        WHERE left_article_key = ? OR right_article_key = ?
                    )
                    """, articleKey, articleKey);
            jdbc.update("""
                    DELETE FROM cluster.fact_evaluation_pair
                    WHERE left_article_key = ? OR right_article_key = ?
                    """, articleKey, articleKey);
            jdbc.update("DELETE FROM lean.sample_article WHERE article_key = ?", articleKey);
        }
        for (long eventKey : dropEvents) {
            jdbc.update("UPDATE cluster.dim_event SET story_key = NULL WHERE event_key = ?", eventKey);
            jdbc.update("DELETE FROM cluster.fact_lesson WHERE event_key = ?", eventKey);
            jdbc.update("DELETE FROM cluster.fact_membership WHERE event_key = ?", eventKey);
            jdbc.update("DELETE FROM cluster.fact_briefing WHERE event_key = ?", eventKey);
            jdbc.update("DELETE FROM cluster.fact_posting WHERE event_key = ?", eventKey);
            jdbc.update("DELETE FROM cluster.dim_event WHERE event_key = ?", eventKey);
        }
        for (long articleKey : drop) {
            jdbc.update("DELETE FROM ingest.bridge_article_source WHERE article_key = ?", articleKey);
            jdbc.update("DELETE FROM ingest.fact_article WHERE article_key = ?", articleKey);
            jdbc.update("DELETE FROM ingest.dim_article WHERE article_key = ?", articleKey);
        }
        return drop.size();
    }
}
