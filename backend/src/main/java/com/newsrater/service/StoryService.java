package com.newsrater.service;

import com.newsrater.dto.ArticleDto;
import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.CreateStoryRequest;
import com.newsrater.dto.EditorialNoteDto;
import com.newsrater.dto.RatedSourceDto;
import com.newsrater.dto.SideHeadlineDto;
import com.newsrater.dto.StoryDto;
import com.newsrater.dto.StorySearchHitDto;
import com.newsrater.dto.StorySummaryDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.model.Story;
import com.newsrater.repository.ArticleRepository;
import com.newsrater.repository.ProposalLean;
import com.newsrater.repository.StoryRepository;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Orchestrates creating, listing, and reading stories. */
@Service
public class StoryService {

    private static final Logger log = LoggerFactory.getLogger(StoryService.class);

    private final StoryRepository stories;
    private final ArticleRepository articles;
    private final ArticleFetchService fetchService;
    private final OutletMatcher outletMatcher;
    private final Summarizer summarizer;
    private final BiasDistributionService distributionService;
    private final ProposalLean proposals;
    private final EditorialNotes editorial;
    /** Newest story whose page had no usable photo, so list does not fetch it again. */
    private final Set<Long> leadImageMisses = ConcurrentHashMap.newKeySet();

    public StoryService(StoryRepository stories,
                        ArticleRepository articles,
                        ArticleFetchService fetchService,
                        OutletMatcher outletMatcher,
                        Summarizer summarizer,
                        BiasDistributionService distributionService,
                        ProposalLean proposals,
                        EditorialNotes editorial) {
        this.stories = stories;
        this.articles = articles;
        this.fetchService = fetchService;
        this.outletMatcher = outletMatcher;
        this.summarizer = summarizer;
        this.distributionService = distributionService;
        this.proposals = proposals;
        this.editorial = editorial;
    }

    @Transactional
    public StoryDto create(CreateStoryRequest request) {
        List<String> urls = normalizeUrls(request.urls());
        if (urls.isEmpty()) {
            throw new IllegalArgumentException("At least one valid URL is required");
        }

        Story story = new Story(deriveTitle(request.title()), Story.Origin.MANUAL);

        for (String url : urls) {
            Article article = buildArticle(url);
            story.addArticle(article);
        }

        // Title: fall back to the first successfully fetched headline.
        if (isBlank(request.title())) {
            story.getArticles().stream()
                    .filter(a -> a.getFetchStatus() == Article.FetchStatus.OK && !isBlank(a.getTitle()))
                    .findFirst()
                    .ifPresent(a -> story.setTitle(a.getTitle()));
        }

        story.setSummary(summarizer.summarize(story.getTitle(), story.getArticles()));

        Story saved = stories.save(story);
        StoryDto dto = toDto(saved, proposals.latestNonAbstain());
        log.info("story.create urls={} untracked={}", urls.size(), dto.distribution().untracked());
        return dto;
    }

    /**
     * One briefing for a feed headline. Skips a URL already stored on a story.
     * Returns false when the URL is blank or already used.
     */
    @Transactional
    public boolean openHeadline(String title, String url) {
        List<String> urls = normalizeUrls(List.of(url));
        if (urls.isEmpty() || articles.existsByUrl(urls.get(0))) {
            return false;
        }
        create(new CreateStoryRequest(isBlank(title) ? null : title.trim(), List.of(urls.get(0))));
        return true;
    }

    /**
     * Writes origin {@code CLUSTERED} from headlines the caller already checked
     * against an approved enabled source. Does not fetch. An empty list deletes
     * the story so a rejected last article does not keep its wording.
     */
    @Transactional
    public Long syncClustered(Long storyId, String title, String overview, List<ClusteredHeadline> headlines) {
        if (headlines == null || headlines.isEmpty()) {
            if (storyId != null) {
                stories.findById(storyId).ifPresent(story -> {
                    stories.delete(story);
                    stories.flush();
                });
            }
            return null;
        }
        Story story = storyId == null ? null : stories.findById(storyId).orElse(null);
        if (story == null) {
            story = new Story(title, Story.Origin.CLUSTERED);
        }
        story.setTitle(title);
        story.setSummary(overview);
        story.setOrigin(Story.Origin.CLUSTERED);
        story.getArticles().clear();
        for (ClusteredHeadline headline : headlines) {
            if (headline == null || isBlank(headline.url()) || isBlank(headline.title())) {
                continue;
            }
            String domain = Optional.ofNullable(DomainUtil.registrableDomain(headline.url()))
                    .orElseGet(() -> Optional.ofNullable(DomainUtil.publisherHost(headline.url())).orElse("unknown"));
            Article article = new Article(headline.url(), domain);
            outletMatcher.match(headline.url()).ifPresent(article::setOutlet);
            article.setFetchStatus(Article.FetchStatus.OK);
            article.setTitle(headline.title());
            article.setExcerpt(headline.title());
            article.setImageUrl(ArticleFetchService.storyPhoto(headline.imageUrl()));
            article.setPublishedAt(headline.publishedAt());
            story.addArticle(article);
        }
        Story saved = stories.saveAndFlush(story);
        return saved.getId();
    }

    /** Opens a new CLUSTERED story. The caller has already checked the source grant. */
    @Transactional
    public Long openClustered(String title, String overview, List<ClusteredHeadline> headlines) {
        return syncClustered(null, title, overview, headlines);
    }

    /**
     * Hides or shows a story for readers. A hidden story is left out of the list, search, and Latest,
     * and opening it is a 404. Its rows stay, and clustering keeps the flag when it syncs the story.
     */
    @Transactional
    public boolean setHidden(Long id, boolean hidden, String by) {
        Story story = id == null ? null : stories.findById(id).orElse(null);
        if (story == null || story.isHidden() == hidden) {
            return false;
        }
        if (hidden) {
            story.hide(java.time.Instant.now(), by);
        } else {
            story.show();
        }
        stories.saveAndFlush(story);
        return true;
    }

    /** Sets the headline readers see. Clustering keeps an administrator's headline through its override. */
    @Transactional
    public boolean setTitle(Long id, String title) {
        Story story = id == null || isBlank(title) ? null : stories.findById(id).orElse(null);
        if (story == null) {
            return false;
        }
        story.setTitle(title.trim());
        stories.saveAndFlush(story);
        return true;
    }

    /** Readers can open this story: it has an article (or was pasted) and is not hidden. */
    public static boolean visible(Story story) {
        if (story.isHidden() || CatalogDesk.excluded(story.getTitle())) {
            return false;
        }
        if (story.getOrigin() == Story.Origin.CLUSTERED) {
            return story.getArticles().stream().anyMatch(article ->
                    !CatalogDesk.excluded(article.getTitle()) && !CatalogDesk.musicPublisher(article.getUrl()));
        }
        return true;
    }

    /** Articles a reader still sees. Off-catalog headlines stay off the briefing. */
    private static List<Article> readerArticles(Story story) {
        return story.getArticles().stream()
                .filter(article -> !CatalogDesk.excluded(article.getTitle())
                        && !CatalogDesk.musicPublisher(article.getUrl()))
                .toList();
    }

    @Transactional
    public List<StorySummaryDto> list() {
        Map<String, Bias> proposed = BiasDistributionService.normalize(proposals.latestNonAbstain());
        List<Story> ordered = stories.findAllByOrderByCreatedAtDesc().stream()
                .filter(StoryService::visible)
                .toList();
        ensureNewestLeadImage(ordered);
        return ordered.stream()
                .map(story -> {
                    List<Article> articles = readerArticles(story);
                    String image = pickLeadImageUrl(articles);
                    List<EditorialNoteDto> notes = editorial.forStory(story, articles);
                    return StorySummaryDto.from(
                            story,
                            distributionService.compute(articles, proposed),
                            image,
                            briefingSummary(story, articles),
                            CoverageComparison.difference(articles),
                            CoverageComparison.sources(articles),
                            sideHeadlines(articles),
                            ReadingMetadata.from(story, articles, notes, image, proposed));
                })
                .toList();
    }

    /**
     * Rows for the search panel. Stored photos and rated outlet names only.
     * Does not fetch pages or compute the coverage curve.
     */
    @Transactional(readOnly = true)
    public List<StorySearchHitDto> searchIndex() {
        return stories.findAllForSearchIndex().stream()
                .filter(StoryService::visible)
                .map(story -> {
                    List<Article> articles = readerArticles(story);
                    return new StorySearchHitDto(
                            story.getId(),
                            story.getTitle(),
                            story.getCreatedAt(),
                            articles.size(),
                            pickLeadImageUrl(articles),
                            briefingSummary(story, articles),
                            outletNames(articles));
                })
                .toList();
    }

    /**
     * The landing lead is the newest briefing. A clustered row keeps the feed
     * photo when that URL has one. When it does not, the first list fetches
     * one image URL.
     */
    private void ensureNewestLeadImage(List<Story> ordered) {
        if (ordered.isEmpty()) {
            return;
        }
        Story story = ordered.get(0);
        if (pickLeadImageUrl(story.getArticles()) != null) {
            return;
        }
        Long id = story.getId();
        if (id != null && leadImageMisses.contains(id)) {
            return;
        }
        int attempts = 0;
        for (Article article : story.getArticles()) {
            if (attempts >= 3) {
                break;
            }
            if (article.getFetchStatus() != Article.FetchStatus.OK || isBlank(article.getUrl())) {
                continue;
            }
            if (!isBlank(article.getImageUrl()) && !ArticleFetchService.isGenericImage(article.getImageUrl())) {
                continue;
            }
            attempts++;
            ArticleFetchService.FetchResult result = fetchService.fetch(article.getUrl());
            if (result.ok()
                    && !isBlank(result.imageUrl())
                    && !ArticleFetchService.isGenericImage(result.imageUrl())) {
                article.setImageUrl(result.imageUrl());
                return;
            }
        }
        if (id != null) {
            leadImageMisses.add(id);
        }
    }

    @Transactional(readOnly = true)
    public Optional<StoryDto> get(Long id) {
        Map<String, Bias> proposed = proposals.latestNonAbstain();
        return stories.findById(id)
                .filter(StoryService::visible)
                .map(story -> toDto(story, proposed));
    }

    /**
     * Combined Left / Center / Right coverage for the stories a reader opened.
     * Each visible article is counted once. Unknown and hidden ids are skipped.
     * Percents use the same rounding as a single story.
     */
    @Transactional(readOnly = true)
    public BiasDistributionDto distributionFor(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return distributionService.fromCounts(0, 0, 0, 0);
        }
        Map<String, Bias> proposed = proposals.latestNonAbstain();
        LinkedHashSet<Long> unique = new LinkedHashSet<>();
        for (Long id : ids) {
            if (id != null && id > 0) {
                unique.add(id);
            }
            if (unique.size() >= 200) {
                break;
            }
        }
        List<Article> articles = new ArrayList<>();
        for (Long id : unique) {
            stories.findById(id)
                    .filter(StoryService::visible)
                    .ifPresent(story -> articles.addAll(readerArticles(story)));
        }
        return distributionService.compute(articles, proposed);
    }

    private StoryDto toDto(Story story, Map<String, Bias> proposed) {
        List<Article> storyArticles = readerArticles(story);
        List<ArticleDto> articles = storyArticles.stream()
                .map(article -> ArticleDto.from(article, distributionService.countedBias(article, proposed)))
                .toList();
        return StoryDto.from(story, distributionService.compute(storyArticles, proposed), articles,
                editorial.forStory(story, storyArticles));
    }

    private Article buildArticle(String url) {
        String domain = Optional.ofNullable(DomainUtil.registrableDomain(url)).orElse(url);
        Article article = new Article(url, domain);

        outletMatcher.match(url).ifPresent(article::setOutlet);

        ArticleFetchService.FetchResult result = fetchService.fetch(url);
        if (result.ok()) {
            article.setFetchStatus(Article.FetchStatus.OK);
            article.setTitle(result.title());
            article.setExcerpt(result.excerpt());
            article.setImageUrl(result.imageUrl());
            article.setPublishedAt(result.publishedAt());
        } else {
            article.setFetchStatus(Article.FetchStatus.FAILED);
            article.setFetchError(result.error());
            log.info("story.fetch.fail url={} error={}", url, result.error());
            // Keep a readable title even when extraction failed.
            Outlet outlet = article.getOutlet();
            article.setTitle(outlet != null ? outlet.getName() + " \u2013 " + domain : domain);
        }
        return article;
    }

    /** Split newlines, trim, keep http(s) only, de-duplicate preserving order. */
    private List<String> normalizeUrls(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        for (String entry : raw) {
            if (entry == null) {
                continue;
            }
            for (String part : entry.split("\\r?\\n")) {
                String url = part.trim();
                if (url.isEmpty()) {
                    continue;
                }
                if (!url.matches("(?i)^https?://.*")) {
                    url = "https://" + url;
                }
                if (seen.add(url)) {
                    result.add(url);
                }
            }
        }
        return result;
    }

    /**
     * First fetched-ok headline with a title for each Left, Center, and Right
     * bucket. Lean Left counts as Left, and Lean Right as Right. Untracked
     * outlets and failed fetches are skipped. Order is Left, Center, Right.
     */
    static List<SideHeadlineDto> sideHeadlines(List<Article> articles) {
        if (articles == null) {
            return List.of();
        }
        Map<Bias.Side, SideHeadlineDto> picked = new EnumMap<>(Bias.Side.class);
        for (Article article : articles) {
            if (article.getFetchStatus() != Article.FetchStatus.OK || isBlank(article.getTitle())) {
                continue;
            }
            Bias.Side side = article.bias().side();
            if (side == null || picked.containsKey(side)) {
                continue;
            }
            Outlet outlet = article.getOutlet();
            String outletName = outlet != null ? outlet.getName() : article.getDomain();
            picked.put(side, new SideHeadlineDto(side.name(), outletName, article.getTitle().trim()));
        }
        List<SideHeadlineDto> headlines = new ArrayList<>();
        for (Bias.Side side : Bias.Side.values()) {
            SideHeadlineDto headline = picked.get(side);
            if (headline != null) {
                headlines.add(headline);
            }
        }
        return List.copyOf(headlines);
    }

    /** Clustered rows keep the stored overview. Manual rows use the fetched lede. */
    private static String briefingSummary(Story story, List<Article> articles) {
        return story.getOrigin() == Story.Origin.CLUSTERED
                ? story.getSummary()
                : CoverageComparison.lede(articles);
    }

    /** Rated outlet names, in article order, with repeats dropped. */
    private static List<String> outletNames(List<Article> articles) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (RatedSourceDto source : CoverageComparison.sources(articles)) {
            names.add(source.outletName());
        }
        return List.copyOf(names);
    }

    /**
     * First successfully fetched, non-generic photo in story order
     * ({@code @OrderBy("id ASC")}). Null when every article lacks a real image.
     */
    private static String pickLeadImageUrl(List<Article> articles) {
        if (articles == null) {
            return null;
        }
        for (Article article : articles) {
            if (article.getFetchStatus() != Article.FetchStatus.OK) {
                continue;
            }
            String imageUrl = article.getImageUrl();
            if (isBlank(imageUrl) || ArticleFetchService.isGenericImage(imageUrl)) {
                continue;
            }
            return imageUrl;
        }
        return null;
    }

    private String deriveTitle(String title) {
        return isBlank(title) ? "Untitled story" : title.trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
