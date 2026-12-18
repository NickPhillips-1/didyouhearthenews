package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.FeedItemDto;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IngestFeedServiceTest {

    private IngestTestBox box;
    private IngestFeedService feeds;

    @BeforeEach
    void setUp() {
        box = IngestTestBox.open();
        feeds = new IngestFeedService(box.jdbc, new BiasDistributionService(), () -> Map.of());
    }

    @AfterEach
    void tearDown() {
        box.close();
    }

    @Test
    void returnsAtMostEightNewestArticles() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        for (int i = 0; i < 10; i++) {
            insertArticle(
                    "example",
                    "https://example.com/n" + i,
                    "Headline " + i,
                    now.minus(Duration.ofMinutes(i + 1)));
        }

        assertThat(feeds.list())
                .extracting(FeedItemDto::headline)
                .containsExactly(
                        "Headline 0",
                        "Headline 1",
                        "Headline 2",
                        "Headline 3",
                        "Headline 4",
                        "Headline 5",
                        "Headline 6",
                        "Headline 7");
    }

    @Test
    void leavesOutALifeDeskHeadline() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle(
                "example",
                "https://example.com/game",
                "Frisco Football Classic tips off tonight",
                now.minus(Duration.ofMinutes(1)));
        insertArticle(
                "example",
                "https://example.com/senate",
                "Senate passes the farm bill",
                now.minus(Duration.ofMinutes(2)));

        assertThat(feeds.list())
                .extracting(FeedItemDto::headline)
                .containsExactly("Senate passes the farm bill");
    }

    @Test
    void returnsOnlyArticlesPublishedInTheLastDay() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertArticle("example", "https://example.com/old", "Old headline", now.minus(Duration.ofHours(25)));

        List<FeedItemDto> items = feeds.list();

        assertThat(items)
                .extracting(FeedItemDto::publisherName, FeedItemDto::headline, FeedItemDto::url)
                .containsExactly(tuple("Example", "Recent headline", "https://example.com/recent"));
        assertThat(items.get(0).publishedAt()).isAfter(now.minus(Duration.ofHours(24)));
        assertThat(items.get(0).imageUrl()).isNull();
        assertThat(items.get(0).distribution())
                .isEqualTo(new BiasDistributionDto(0, 0, 0, 1, 0, 0, 0, 0));
        assertThat(items.get(0).storyId()).isNull();
    }

    @Test
    void linksTheBriefingWhoseTitleIsTheHeadline() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        long storyId = insertOpenedStory("Recent headline", "https://example.com/recent");
        insertOpenedStory("A different briefing", "https://example.com/recent");

        assertThat(feeds.list()).extracting(FeedItemDto::storyId).containsExactly(storyId);
    }

    @Test
    void doesNotLinkABriefingThatOnlySharesTheUrl() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertOpenedStory("Browns fans after the game", "https://example.com/recent");

        assertThat(feeds.list()).extracting(FeedItemDto::storyId).containsExactly((Long) null);
        assertThat(feeds.list()).extracting(FeedItemDto::awaitingReview).containsExactly(false);
    }

    @Test
    void linksThePublishedEventWhenTheHeadlineIsAnApprovedMember() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle(
                "example",
                "https://example.com/senate",
                "Senate passes the aviation bill",
                now.minus(Duration.ofMinutes(1)));
        insertArticle(
                "example",
                "https://example.com/house",
                "House sends the aviation bill",
                now.minus(Duration.ofMinutes(2)));
        long eventStory = insertOpenedStory(
                "Senate passes the aviation bill", "https://example.com/senate", "CLUSTERED");
        long decoy = insertOpenedStory(
                "House sends the aviation bill", "https://example.com/house", "MANUAL");
        long eventKey = insertEvent(
                articleKey("https://example.com/senate"),
                "Senate passes the aviation bill",
                eventStory);
        insertMembership(articleKey("https://example.com/senate"), eventKey, "APPROVED");
        insertMembership(articleKey("https://example.com/house"), eventKey, "APPROVED");

        assertThat(feeds.list())
                .extracting(FeedItemDto::headline, FeedItemDto::storyId, FeedItemDto::awaitingReview)
                .containsExactly(
                        tuple("Senate passes the aviation bill", eventStory, false),
                        tuple("House sends the aviation bill", eventStory, false));
        assertThat(decoy).isNotEqualTo(eventStory);
    }

    @Test
    void leavesAReviewHeadlineOffTheBriefing() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle(
                "example",
                "https://example.com/senate",
                "Senate passes the aviation bill",
                now.minus(Duration.ofMinutes(1)));
        long manual = insertOpenedStory(
                "Senate passes the aviation bill", "https://example.com/senate", "MANUAL");
        long eventStory = insertOpenedStory(
                "The aviation bill", "https://example.com/other", "CLUSTERED");
        long eventKey = insertEvent(
                articleKey("https://example.com/senate"),
                "Senate passes the aviation bill",
                eventStory);
        insertMembership(articleKey("https://example.com/senate"), eventKey, "PENDING");

        assertThat(feeds.list())
                .extracting(FeedItemDto::headline, FeedItemDto::storyId, FeedItemDto::awaitingReview)
                .containsExactly(tuple("Senate passes the aviation bill", null, true));
        assertThat(manual).isNotEqualTo(eventStory);
    }

    @Test
    void doesNotLinkAnApprovedMemberUntilTheEventIsPublished() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle(
                "example",
                "https://example.com/house",
                "House sends the aviation bill",
                now.minus(Duration.ofMinutes(1)));
        long eventKey = insertEvent(articleKey("https://example.com/house"), "Senate passes the aviation bill", null);
        insertMembership(articleKey("https://example.com/house"), eventKey, "APPROVED");

        assertThat(feeds.list())
                .extracting(FeedItemDto::storyId, FeedItemDto::awaitingReview)
                .containsExactly(tuple(null, false));
    }

    @Test
    void barsTheCatalogLeanForTheHostBeforeTheRegistrableDomain() {
        Instant now = Instant.now();
        insertOutlet("video.example.com", "Video Example", Bias.CENTER);
        insertOutlet("example.com", "Example", Bias.LEFT);
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://video.example.com/clip", "Video headline", now.minus(Duration.ofMinutes(1)));
        insertArticle("example", "https://www.example.com/story", "Site headline", now.minus(Duration.ofMinutes(2)));

        assertThat(feeds.list()).extracting(FeedItemDto::headline, FeedItemDto::distribution)
                .containsExactly(
                        tuple("Video headline", new BiasDistributionDto(0, 1, 0, 0, 1, 0, 100, 0)),
                        tuple("Site headline", new BiasDistributionDto(1, 0, 0, 0, 1, 100, 0, 0)));
    }

    @Test
    void usesAProposalWhenTheCatalogHasNoSide() {
        feeds = new IngestFeedService(
                box.jdbc,
                new BiasDistributionService(),
                () -> Map.of("example.com", Bias.LEAN_RIGHT));
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));

        assertThat(feeds.list()).extracting(FeedItemDto::distribution)
                .containsExactly(new BiasDistributionDto(0, 0, 1, 0, 1, 0, 0, 100));
    }

    @Test
    void usesTheFeedPhotoWhenNoBriefingPhotoIsStored() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        setFeedImage("Recent headline", "https://cdn.example/feed.jpg");

        assertThat(feeds.list()).extracting(FeedItemDto::imageUrl)
                .containsExactly("https://cdn.example/feed.jpg");
    }

    @Test
    void prefersTheBriefingPhotoOverTheFeedPhoto() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        setFeedImage("Recent headline", "https://cdn.example/feed.jpg");
        insertBriefingPhoto("https://example.com/recent", "https://cdn.example/briefing.jpg");

        assertThat(feeds.list()).extracting(FeedItemDto::imageUrl)
                .containsExactly("https://cdn.example/briefing.jpg");
    }

    @Test
    void omitsAGenericFeedPhoto() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        setFeedImage(
                "Recent headline",
                "https://media.npr.org/include/images/tracking/npr-rss-pixel.png");

        assertThat(feeds.list()).extracting(FeedItemDto::imageUrl).containsExactly((String) null);
    }

    @Test
    void usesTheBriefingPhotoForThatUrl() {
        Instant now = Instant.now();
        insertPublisher("example", "Example");
        insertSource("example", "example-wire", true, true, true);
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
        insertSource("example", "example-wire", true, true, true);
        insertArticle("example", "https://example.com/recent", "Recent headline", now.minus(Duration.ofHours(1)));
        insertBriefingPhoto(
                "https://example.com/recent",
                "https://media.npr.org/include/images/facebook-default-wide.jpg");

        assertThat(feeds.list()).extracting(FeedItemDto::imageUrl).containsExactly((String) null);
    }

    @Test
    void returnsAHeadlineOnlyWhenTheCurrentSourceIsApprovedAndEnabled() {
        Instant now = Instant.now();
        insertPublisher("npr", "NPR");
        insertSource("npr", "npr-politics", true, true, true);
        insertArticle("npr", "https://npr.org/senate", "Senate sets the vote", now.minus(Duration.ofHours(1)));

        insertPublisher("nasa", "NASA");
        insertArticle("nasa", "https://www.nasa.gov/storm", "Storm over the coast", now.minus(Duration.ofHours(1)));
        insertSource("nasa", "nasa-old", true, true, false);
        insertSource("nasa", "nasa-main", false, false, true);

        assertThat(feeds.list())
                .extracting(FeedItemDto::publisherName, FeedItemDto::headline, FeedItemDto::url)
                .containsExactly(tuple("NPR", "Senate sets the vote", "https://npr.org/senate"));
        assertThat(headlines("Storm over the coast")).isEqualTo(1);
        assertThat(headlines("Senate sets the vote")).isEqualTo(1);
    }

    @Test
    void hidesAHeadlineWhenTheCurrentSourceIsDisabled() {
        Instant now = Instant.now();
        insertPublisher("nasa", "NASA");
        insertSource("nasa", "nasa-main", true, false, true);
        insertArticle("nasa", "https://www.nasa.gov/storm", "Storm over the coast", now.minus(Duration.ofHours(1)));

        assertThat(feeds.list()).isEmpty();
        assertThat(headlines("Storm over the coast")).isEqualTo(1);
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

    /**
     * {@code enabled} requires {@code approved} and a review time. A disabled
     * source may still be approved.
     */
    private void insertSource(
            String publisherCode,
            String sourceCode,
            boolean approved,
            boolean enabled,
            boolean current) {
        Instant now = Instant.now();
        box.jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, approved, reviewed_at, enabled, is_current,
                    valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, 'RSS', ?, ?, ?, ?, ?, ?, ?, 'ingest', 'ingest', 1)
                """,
                sourceCode,
                publisherCode,
                approved,
                SqlTime.ts(approved ? now : null),
                enabled,
                current,
                SqlTime.ts(now),
                SqlTime.ts(now),
                SqlTime.ts(now));
    }

    private int headlines(String headline) {
        Integer count = box.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_article WHERE headline = ?",
                Integer.class,
                headline);
        return count == null ? 0 : count;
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

    private void insertOutlet(String domain, String name, Bias bias) {
        box.jdbc.update(
                "INSERT INTO dim_outlet (domain, name, bias) VALUES (?, ?, ?)",
                domain, name, bias.name());
    }

    private void setFeedImage(String headline, String imageUrl) {
        box.jdbc.update(
                "UPDATE ingest.fact_article SET image_url = ? WHERE headline = ?",
                imageUrl, headline);
    }

    private long insertOpenedStory(String title, String url) {
        return insertOpenedStory(title, url, "MANUAL");
    }

    private long insertOpenedStory(String title, String url, String origin) {
        Instant now = Instant.now();
        int dateKey = Integer.parseInt(now.toString().substring(0, 10).replace("-", ""));
        box.jdbc.update("""
                INSERT INTO dim_story (title, origin, created_at, created_date_key)
                VALUES (?, ?, ?, ?)
                """, title, origin, SqlTime.ts(now), dateKey);
        Long storyKey = box.jdbc.queryForObject(
                "SELECT MAX(story_key) FROM dim_story WHERE title = ?",
                Long.class,
                title);
        box.jdbc.update("""
                INSERT INTO fact_article (url, story_key, fetch_status, domain)
                VALUES (?, ?, 'OK', 'example.com')
                """, url, storyKey);
        return storyKey == null ? 0L : storyKey;
    }

    private long articleKey(String url) {
        Long key = box.jdbc.queryForObject(
                "SELECT article_key FROM ingest.dim_article WHERE canonical_url = ?",
                Long.class,
                url);
        return key == null ? 0L : key;
    }

    private long insertEvent(long coreArticleKey, String headline, Long storyKey) {
        box.jdbc.update("""
                INSERT INTO cluster.dim_event (
                    story_key, core_article_key, core_headline, member_version, opened_at)
                VALUES (?, ?, ?, 1, ?)
                """,
                storyKey,
                coreArticleKey,
                headline,
                SqlTime.ts(Instant.now()));
        Long eventKey = box.jdbc.queryForObject(
                "SELECT event_key FROM cluster.dim_event WHERE core_article_key = ?",
                Long.class,
                coreArticleKey);
        return eventKey == null ? 0L : eventKey;
    }

    private void insertMembership(long articleKey, long eventKey, String state) {
        box.jdbc.update("""
                INSERT INTO cluster.fact_membership (article_key, event_key, state)
                VALUES (?, ?, ?)
                """,
                articleKey,
                eventKey,
                state);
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
