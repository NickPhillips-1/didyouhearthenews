package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.newsrater.dto.FeedItemDto;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IngestFeedServiceTest {

    private IngestTestBox box;
    private IngestFeedService feeds;

    @BeforeEach
    void setUp() {
        box = IngestTestBox.open();
        feeds = new IngestFeedService(box.jdbc);
    }

    @AfterEach
    void tearDown() {
        box.close();
    }

    @Test
    void returnsOnlyArticlesPublishedInTheLastDay() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertArticle("example", "https://example.com/old", "Old headline", now.minus(Duration.ofHours(25)));

        List<FeedItemDto> items = feeds.list();

        assertThat(items)
                .extracting(FeedItemDto::publisherName, FeedItemDto::headline, FeedItemDto::url)
                .containsExactly(tuple("Example", "Recent headline", "https://example.com/recent"));
        assertThat(items.get(0).publishedAt()).isAfter(now.minus(Duration.ofHours(24)));
        assertThat(items.get(0).imageUrl()).isNull();
    }

    @Test
    void usesTheBriefingPhotoForThatUrl() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertBriefingPhoto("https://example.com/recent", "https://cdn.example/photo.jpg");

        List<FeedItemDto> items = feeds.list();

        assertThat(items).extracting(FeedItemDto::imageUrl)
                .containsExactly("https://cdn.example/photo.jpg");
    }

    @Test
    void omitsAShareDefault() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertBriefingPhoto(
                "https://example.com/recent",
                "https://media.npr.org/include/images/facebook-default-wide.jpg");

        assertThat(feeds.list()).extracting(FeedItemDto::imageUrl).containsExactly((String) null);
    }

    private void insertPublisher(String code, String name) {
        Instant now = Instant.now();
        box.jdbc.update("""
                INSERT INTO ingest.dim_publisher (
                    publisher_code, name, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, TRUE, ?, ?, ?, 'ingest', 'ingest', 1)
                """, code, name, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
    }

    private void insertArticle(String publisherCode, String url, String headline, Instant publishedAt) {
        Instant now = Instant.now();
        box.jdbc.update("""
                INSERT INTO ingest.dim_article (
                    publisher_code, canonical_url, inserted_at, updated_at,
                    inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, 'ingest', 'ingest', 1)
                """, publisherCode, url, SqlTime.ts(now), SqlTime.ts(now));
        Long articleKey = box.jdbc.queryForObject(
                "SELECT article_key FROM ingest.dim_article WHERE canonical_url = ?",
                Long.class, url);
        box.jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_at,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, 'ingest', 'ingest', 1)
                """,
                articleKey, publisherCode, headline, SqlTime.ts(publishedAt),
                SqlTime.ts(now), SqlTime.ts(now));
    }

    private void insertBriefingPhoto(String url, String imageUrl) {
        Instant now = Instant.now();
        int dateKey = Integer.parseInt(now.toString().substring(0, 10).replace("-", ""));
        box.jdbc.update("""
                INSERT INTO dim_story (title, origin, created_at, created_date_key)
                VALUES ('Briefing', 'MANUAL', ?, ?)
                """, SqlTime.ts(now), dateKey);
        Long storyKey = box.jdbc.queryForObject(
                "SELECT story_key FROM dim_story WHERE title = 'Briefing'", Long.class);
        box.jdbc.update("""
                INSERT INTO fact_article (url, image_url, story_key, fetch_status, domain)
                VALUES (?, ?, ?, 'OK', 'example.com')
                """, url, imageUrl, storyKey);
    }
}
