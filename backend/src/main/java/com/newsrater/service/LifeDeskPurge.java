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
 * Drops briefings filed under Sports, Entertainment, Education, or Lifestyle,
 * and drops articles on any other briefing that belong to those desks.
 * Saved reader desks for those four ids are cleared. Clustering will not copy them back.
 */
@Component
public class LifeDeskPurge {

    private static final Logger log = LoggerFactory.getLogger(LifeDeskPurge.class);

    private final StoryRepository stories;
    private final JdbcTemplate jdbc;

    public LifeDeskPurge(StoryRepository stories, JdbcTemplate jdbc) {
        this.stories = stories;
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(20)
    @Transactional
    public void remove() {
        int followed = jdbc.update("""
                DELETE FROM reader_interest
                WHERE topic_id IN ('sports', 'entertainment', 'education', 'lifestyle')
                """);
        List<Story> dropStories = new ArrayList<>();
        int looseArticles = 0;
        for (Story story : stories.findAll()) {
            if (LifeDesk.excluded(story.getTitle())) {
                dropStories.add(story);
                continue;
            }
            List<Article> drop = story.getArticles().stream()
                    .filter(article -> LifeDesk.excluded(article.getTitle()))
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
        if (dropStories.isEmpty() && looseArticles == 0 && followed == 0) {
            return;
        }
        log.info("life-desk.removed stories={} articles={} followed={}",
                dropStories.size(), storyArticles + looseArticles, followed);
    }
}
