package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.newsrater.dto.ArticleDto;
import com.newsrater.dto.CreateStoryRequest;
import com.newsrater.dto.ReadingDto;
import com.newsrater.dto.SideHeadlineDto;
import com.newsrater.dto.StoryDto;
import com.newsrater.dto.StorySearchHitDto;
import com.newsrater.dto.StorySummaryDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.model.Story;
import com.newsrater.repository.ArticleRepository;
import com.newsrater.repository.OutletRepository;
import com.newsrater.repository.StoryRepository;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class StoryServiceTest {

    private final java.util.Map<String, ArticleFetchService.FetchResult> fetches = new java.util.HashMap<>();
    private final java.util.Map<String, Bias> proposed = new java.util.HashMap<>();
    private final Set<String> knownUrls = new HashSet<>();
    private final java.util.List<Story> savedStories = new java.util.ArrayList<>();
    private final java.util.List<String> fetchedUrls = new java.util.ArrayList<>();
    private StoryService service;

    @BeforeEach
    void setUp() {
        fetches.clear();
        proposed.clear();
        knownUrls.clear();
        savedStories.clear();
        fetchedUrls.clear();
        ArticleFetchService fetchService = new ArticleFetchService() {
            @Override
            public FetchResult fetch(String url) {
                fetchedUrls.add(url);
                return fetches.getOrDefault(url, ok("Headline"));
            }
        };
        service = new StoryService(
                stories(),
                articles(),
                fetchService,
                new OutletMatcher(outlets()),
                (title, articles) -> "summary",
                new BiasDistributionService(),
                () -> proposed,
                new EditorialNotes());
    }

    @Test
    void newestBriefingWithoutAPhotoFetchesOne() {
        Story story = new Story("Amish country", Story.Origin.CLUSTERED);
        Article article = new Article(
                "https://example-desk.test/amish",
                "example-desk.test");
        article.setFetchStatus(Article.FetchStatus.OK);
        article.setTitle("Amish country");
        story.addArticle(article);
        savedStories.add(story);
        fetches.put(
                "https://example-desk.test/amish",
                new ArticleFetchService.FetchResult(
                        true, "Amish country", "excerpt", null, "https://cdn.example/amish.jpg", null));

        assertThat(service.list()).extracting(summary -> summary.imageUrl())
                .containsExactly("https://cdn.example/amish.jpg");
        assertThat(article.getImageUrl()).isEqualTo("https://cdn.example/amish.jpg");
    }

    @Test
    void searchIndexSkipsPageFetchAndKeepsRatedOutlets() {
        Story empty = new Story("Empty cluster", Story.Origin.CLUSTERED);
        savedStories.add(empty);

        Story story = new Story("Amish country", Story.Origin.CLUSTERED);
        story.setSummary("A stored overview");
        Article article = new Article("https://example-desk.test/amish", "example-desk.test");
        article.setFetchStatus(Article.FetchStatus.OK);
        article.setTitle("Amish country");
        article.setOutlet(new Outlet("example-desk.test", "Example Desk", Bias.CENTER));
        story.addArticle(article);
        savedStories.add(story);
        fetchedUrls.clear();

        List<StorySearchHitDto> hits = service.searchIndex();

        assertThat(fetchedUrls).isEmpty();
        assertThat(hits).extracting(StorySearchHitDto::title).containsExactly("Amish country");
        assertThat(hits.get(0).imageUrl()).isNull();
        assertThat(hits.get(0).summary()).isEqualTo("A stored overview");
        assertThat(hits.get(0).outletNames()).containsExactly("Example Desk");
        assertThat(hits.get(0).articleCount()).isEqualTo(1);
    }

    @Test
    void clusteredHeadlineStoresTheFeedPhotoAndSkipsALogo() {
        service.syncClustered(null, "Harbor bridge", "Overview", List.of(
                new ClusteredHeadline(
                        "https://nytimes.com/bridge",
                        "Harbor bridge reopens",
                        null,
                        "https://static.example/bridge.jpg"),
                new ClusteredHeadline(
                        "https://foxnews.com/seal",
                        "City council adopts a seal",
                        null,
                        "https://cdn.example/logo.png")));

        assertThat(savedStories).singleElement().satisfies(story ->
                assertThat(story.getArticles())
                        .extracting(Article::getUrl, Article::getImageUrl)
                        .containsExactly(
                                tuple("https://nytimes.com/bridge", "https://static.example/bridge.jpg"),
                                tuple("https://foxnews.com/seal", null)));
    }

    @Test
    void newestBriefingKeepsThePhotoItAlreadyHas() {
        Story story = new Story("Already pictured", Story.Origin.CLUSTERED);
        Article article = new Article("https://example.com/pictured", "example.com");
        article.setFetchStatus(Article.FetchStatus.OK);
        article.setImageUrl("https://cdn.example/already.jpg");
        story.addArticle(article);
        savedStories.add(story);
        fetches.put(
                "https://example.com/pictured",
                new ArticleFetchService.FetchResult(
                        true, "Already pictured", "excerpt", null, "https://cdn.example/other.jpg", null));

        assertThat(service.list()).extracting(summary -> summary.imageUrl())
                .containsExactly("https://cdn.example/already.jpg");
    }

    @Test
    void normalizesSplitsDedupesAndPrefixesHttps() {
        StoryDto dto = service.create(new CreateStoryRequest(
                "  ",
                List.of("example.com/a\nhttps://example.com/a\nhttps://example.com/b")));

        assertThat(dto.articles()).extracting(article -> article.url())
                .containsExactly("https://example.com/a", "https://example.com/b");
        assertThat(dto.title()).isEqualTo("Headline");
        assertThat(dto.origin()).isEqualTo("MANUAL");
    }

    @Test
    void fetchFailureDoesNotAbortTheStory() {
        fetches.put("https://ok.example/a", ok("Ok headline"));
        fetches.put("https://bad.example/b",
                new ArticleFetchService.FetchResult(false, null, null, null, null, "timeout"));

        StoryDto dto = service.create(new CreateStoryRequest(
                "Kept title",
                List.of("https://ok.example/a", "https://bad.example/b")));

        assertThat(dto.title()).isEqualTo("Kept title");
        assertThat(dto.articles()).hasSize(2);
        assertThat(dto.articles().get(1).fetchStatus()).isEqualTo(Article.FetchStatus.FAILED.name());
        assertThat(dto.articles().get(1).fetchError()).isEqualTo("timeout");
        assertThat(dto.distribution().untracked()).isEqualTo(2);
        assertThat(dto.distribution().trackedTotal()).isZero();
    }

    @Test
    void sideHeadlinesPickTheFirstOkTitlePerSide() {
        Article failedLeft = article(
                "https://left.example/fail", "nytimes.com", Bias.LEFT, "New York Times",
                "Failed left", Article.FetchStatus.FAILED);
        Article leanLeft = article(
                "https://left.example/a", "cnn.com", Bias.LEAN_LEFT, "CNN",
                "Lean left headline", Article.FetchStatus.OK);
        Article laterLeft = article(
                "https://left.example/b", "nytimes.com", Bias.LEFT, "New York Times",
                "Later left headline", Article.FetchStatus.OK);
        Article blankCenter = article(
                "https://center.example/a", "reuters.com", Bias.CENTER, "Reuters",
                "  ", Article.FetchStatus.OK);
        Article center = article(
                "https://center.example/b", "reuters.com", Bias.CENTER, "Reuters",
                "Center headline", Article.FetchStatus.OK);
        Article untracked = new Article("https://blog.example/a", "blog.example");
        untracked.setTitle("Untracked headline");
        Article right = article(
                "https://right.example/a", "foxnews.com", Bias.RIGHT, "Fox News",
                "Right headline", Article.FetchStatus.OK);

        assertThat(StoryService.sideHeadlines(List.of(
                failedLeft, leanLeft, laterLeft, blankCenter, center, untracked, right)))
                .extracting(SideHeadlineDto::side, SideHeadlineDto::outletName, SideHeadlineDto::title)
                .containsExactly(
                        tuple("LEFT", "CNN", "Lean left headline"),
                        tuple("CENTER", "Reuters", "Center headline"),
                        tuple("RIGHT", "Fox News", "Right headline"));
    }

    @Test
    void openHeadlineSkipsAUrlAlreadyOnAStory() {
        assertThat(service.openHeadline("First", "https://example.com/a")).isTrue();
        assertThat(service.openHeadline("Again", "https://example.com/a")).isFalse();
    }

    @Test
    void displayBiasUsesCatalogOrTheFivePointProposal() {
        proposed.put("example-desk.test", Bias.LEFT);
        proposed.put("reuters.com", Bias.RIGHT);
        proposed.put("lean.example", Bias.LEAN_RIGHT);

        StoryDto dto = service.create(new CreateStoryRequest("Mix", List.of(
                "https://www.example-desk.test/news/a",
                "https://www.reuters.com/world",
                "https://quiet.example/a",
                "https://lean.example/a")));

        assertThat(dto.articles())
                .extracting(ArticleDto::domain, ArticleDto::bias, ArticleDto::biasLabel, ArticleDto::displayBias)
                .containsExactly(
                        tuple("example-desk.test", "UNTRACKED", "Untracked", "LEFT"),
                        tuple("reuters.com", "CENTER", "Center", "CENTER"),
                        tuple("quiet.example", "UNTRACKED", "Untracked", null),
                        tuple("lean.example", "UNTRACKED", "Untracked", "LEAN_RIGHT"));
        assertThat(dto.distribution().left()).isEqualTo(1);
        assertThat(dto.distribution().center()).isEqualTo(1);
        assertThat(dto.distribution().right()).isEqualTo(1);
        assertThat(dto.distribution().untracked()).isEqualTo(1);
    }

    @Test
    void clusteredStoryCountsEveryArticle() {
        Story story = new Story("Two desks", Story.Origin.CLUSTERED);
        story.addArticle(article(
                "https://www.cnn.com/a", "cnn.com", Bias.LEAN_LEFT, "CNN",
                "CNN one", Article.FetchStatus.OK));
        story.addArticle(article(
                "https://www.cnn.com/b", "cnn.com", Bias.LEAN_LEFT, "CNN",
                "CNN two", Article.FetchStatus.OK));
        story.addArticle(article(
                "https://www.foxnews.com/c", "foxnews.com", Bias.RIGHT, "Fox News",
                "Fox one", Article.FetchStatus.OK));
        savedStories.add(story);

        assertThat(service.list()).singleElement().satisfies(summary -> {
            assertThat(summary.articleCount()).isEqualTo(3);
            assertThat(summary.distribution().left()).isEqualTo(2);
            assertThat(summary.distribution().right()).isEqualTo(1);
        });
    }

    @Test
    void pastedStoryKeepsCenterPercentOnCreateAndOnList() {
        StoryDto created = service.create(new CreateStoryRequest("Paste", List.of(
                "https://www.reuters.com/one",
                "https://apnews.com/two",
                "https://www.nytimes.com/three")));
        assertThat(created.origin()).isEqualTo("MANUAL");
        assertThat(created.distribution().centerPct()).isEqualTo(67);
        assertThat(service.list()).extracting(summary -> summary.distribution().centerPct())
                .containsExactly(67);
    }

    @Test
    void listAndGetAttachReadingAndEmptyNotesWhenUnconfigured() {
        Story story = new Story("Harbor vote", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(story, "id", 4L);
        Article first = article(
                "https://www.cnn.com/vote", "cnn.com", Bias.LEAN_LEFT, "CNN",
                "Harbor vote", Article.FetchStatus.OK);
        first.setExcerpt("The council approved the harbor plan on Tuesday.");
        first.setPublishedAt(Instant.parse("2026-01-02T12:00:00Z"));
        first.setImageUrl("https://cdn.example/harbor.jpg");
        Article second = article(
                "https://www.foxnews.com/vote", "foxnews.com", Bias.RIGHT, "Fox News",
                "Harbor vote", Article.FetchStatus.OK);
        second.setExcerpt("Harbor vote");
        story.addArticle(first);
        story.addArticle(second);
        savedStories.add(story);

        StorySummaryDto listed = service.list().get(0);
        ReadingDto reading = listed.reading();
        assertThat(listed.articleCount()).isEqualTo(2);
        assertThat(reading).isNotNull();
        assertThat(reading.origin()).isEqualTo("CLUSTERED");
        assertThat(reading.publicationCount()).isEqualTo(2);
        assertThat(reading.ratedPublicationCount()).isEqualTo(2);
        assertThat(reading.latestReportAt()).isEqualTo(first.getPublishedAt());
        assertThat(reading.headlineOnly()).isFalse();
        assertThat(reading.summary()).isEqualTo("The council approved the harbor plan on Tuesday.");
        assertThat(reading.source()).isEqualTo("CNN");
        assertThat(reading.url()).isEqualTo(first.getUrl());
        assertThat(reading.imageSource()).isEqualTo("CNN");
        assertThat(reading.imageArticleUrl()).isEqualTo(first.getUrl());
        assertThat(reading.photo()).isNull();
        assertThat(reading.hasImpact()).isFalse();
        assertThat(reading.hasEvidence()).isFalse();
        assertThat(reading.developmentAt()).isNull();

        StoryDto detail = service.get(4L).orElseThrow();
        assertThat(detail.notes()).isEmpty();
        assertThat(detail.articles()).hasSize(2);
    }

    @Test
    void openedStoriesShareOneCoverageBar() {
        Story left = new Story("Left desk", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(left, "id", 11L);
        left.addArticle(article(
                "https://www.nytimes.com/one", "nytimes.com", Bias.LEAN_LEFT, "New York Times",
                "Left desk", Article.FetchStatus.OK));
        Story right = new Story("Right desk", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(right, "id", 12L);
        right.addArticle(article(
                "https://www.foxnews.com/two", "foxnews.com", Bias.RIGHT, "Fox News",
                "Right desk", Article.FetchStatus.OK));
        Story hidden = new Story("Hidden desk", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(hidden, "id", 13L);
        hidden.hide(Instant.parse("2026-12-21T12:00:00Z"), "admin@localhost.test");
        hidden.addArticle(article(
                "https://www.reuters.com/three", "reuters.com", Bias.CENTER, "Reuters",
                "Hidden desk", Article.FetchStatus.OK));
        savedStories.add(left);
        savedStories.add(right);
        savedStories.add(hidden);

        var combined = service.distributionFor(List.of(11L, 12L, 13L, 99L, 11L));
        assertThat(combined.left()).isEqualTo(1);
        assertThat(combined.right()).isEqualTo(1);
        assertThat(combined.center()).isEqualTo(0);
        assertThat(combined.trackedTotal()).isEqualTo(2);
        assertThat(combined.leftPct() + combined.centerPct() + combined.rightPct()).isEqualTo(100);
        assertThat(service.distributionFor(List.of()).trackedTotal()).isEqualTo(0);
    }

    @Test
    void blankUrlsAreRejected() {
        assertThatThrownBy(() -> service.create(new CreateStoryRequest("T", List.of("  \n"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("URL");
    }

    private static Article article(
            String url,
            String domain,
            Bias bias,
            String outletName,
            String title,
            Article.FetchStatus status) {
        Article article = new Article(url, domain);
        article.setOutlet(new Outlet(domain, outletName, bias));
        article.setTitle(title);
        article.setFetchStatus(status);
        return article;
    }

    private static ArticleFetchService.FetchResult ok(String title) {
        return new ArticleFetchService.FetchResult(true, title, "excerpt", null, null, null);
    }

    private StoryRepository stories() {
        return proxy(StoryRepository.class, (method, args) -> {
            if ("save".equals(method.getName()) || "saveAndFlush".equals(method.getName())) {
                Story story = (Story) args[0];
                story.getArticles().forEach(article -> knownUrls.add(article.getUrl()));
                savedStories.add(story);
                return story;
            }
            if ("findAllByOrderByCreatedAtDesc".equals(method.getName())
                    || "findAllForSearchIndex".equals(method.getName())) {
                return List.copyOf(savedStories);
            }
            if ("findById".equals(method.getName())) {
                Long id = (Long) args[0];
                return savedStories.stream().filter(story -> id.equals(story.getId())).findFirst();
            }
            return defaultValue(method.getReturnType());
        });
    }

    private ArticleRepository articles() {
        return proxy(ArticleRepository.class, (method, args) -> {
            if ("existsByUrl".equals(method.getName())) {
                return knownUrls.contains(args[0]);
            }
            return defaultValue(method.getReturnType());
        });
    }

    private static OutletRepository outlets() {
        return proxy(OutletRepository.class, (method, args) -> {
            if ("findByDomain".equals(method.getName())) {
                if ("reuters.com".equals(args[0])) {
                    return Optional.of(new Outlet("reuters.com", "Reuters", Bias.CENTER));
                }
                if ("apnews.com".equals(args[0])) {
                    return Optional.of(new Outlet("apnews.com", "Associated Press", Bias.CENTER));
                }
                if ("nytimes.com".equals(args[0])) {
                    return Optional.of(new Outlet("nytimes.com", "New York Times", Bias.LEAN_LEFT));
                }
                return Optional.<Outlet>empty();
            }
            return defaultValue(method.getReturnType());
        });
    }

    private interface Handler {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    private static <T> T proxy(Class<T> type, Handler handler) {
        Object instance = Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (unused, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> type.getSimpleName();
                            case "hashCode" -> 0;
                            default -> false;
                        };
                    }
                    return handler.invoke(method, args);
                });
        return type.cast(instance);
    }

    private static Object defaultValue(Class<?> type) {
        if (type.equals(Optional.class)) {
            return Optional.empty();
        }
        if (type.equals(boolean.class)) {
            return false;
        }
        if (type.equals(int.class) || type.equals(long.class)) {
            return 0;
        }
        return null;
    }
}
