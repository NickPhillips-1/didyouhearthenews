package com.newsrater.management;

import com.newsrater.cluster.ClusterNoted;
import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.repository.ProposalLean;
import com.newsrater.service.BiasDistributionService;
import com.newsrater.service.DomainUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * One in-memory snapshot of every story and group with the aggregates the Stories, Overview, and
 * Political coverage pages filter, sort, and count. Built from seven set-based queries, never one per
 * story. A committed decision, a Management change, or 15 seconds makes the next read rebuild it.
 * Above roughly 50,000 stories this belongs in a materialized table.
 */
@Component
public class ManagementIndex {

    private static final Duration TTL = Duration.ofSeconds(15);

    private final JdbcTemplate jdbc;
    private final SourceIdentity identities;
    private final CoverageCalculator coverage;
    private final BiasDistributionService bias;
    private final ProposalLean proposals;
    private final GroupingSignals signals;
    private final AtomicLong version = new AtomicLong();
    private volatile Snapshot current;
    private volatile long builtVersion = -1;
    private volatile Instant builtAt = Instant.EPOCH;

    public ManagementIndex(
            JdbcTemplate jdbc,
            SourceIdentity identities,
            CoverageCalculator coverage,
            BiasDistributionService bias,
            ProposalLean proposals,
            GroupingSignals signals) {
        this.jdbc = jdbc;
        this.identities = identities;
        this.coverage = coverage;
        this.bias = bias;
        this.proposals = proposals;
        this.signals = signals;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNoted(ClusterNoted noted) {
        version.incrementAndGet();
    }

    /** A Management change, a story edit, or a rating change. The next read rebuilds. */
    public void changed() {
        version.incrementAndGet();
        identities.invalidate();
    }

    public Snapshot snapshot() {
        Snapshot snapshot = current;
        if (fresh(snapshot)) {
            return snapshot;
        }
        synchronized (this) {
            snapshot = current;
            if (fresh(snapshot)) {
                return snapshot;
            }
            long seen = version.get();
            Snapshot built = build();
            current = built;
            builtVersion = seen;
            builtAt = Instant.now();
            return built;
        }
    }

    private boolean fresh(Snapshot snapshot) {
        return snapshot != null && builtVersion == version.get() && Instant.now().isBefore(builtAt.plus(TTL));
    }

    private Snapshot build() {
        Instant now = Instant.now();
        Map<String, Bias> proposed = proposals.latestNonAbstain();
        SourceIdentity.Directory directory = identities.directory();
        Map<String, OutletRow> outlets = outlets();

        Map<Long, StoryRow> stories = new LinkedHashMap<>();
        jdbc.query("""
                SELECT story_key, title, CAST(origin AS VARCHAR(16)) AS origin, created_at, hidden_at
                FROM PUBLIC.dim_story
                """, rs -> {
            long key = rs.getLong("story_key");
            stories.put(key, new StoryRow(key, rs.getString("title"), rs.getString("origin"),
                    Rates.instant(rs, "created_at"), Rates.instant(rs, "hidden_at")));
        });

        Map<Long, List<PublicArticle>> articlesByStory = new HashMap<>();
        jdbc.query("""
                SELECT a.article_key, a.story_key, a.url, a.domain, a.title, a.published_at,
                       o.outlet_key, o.name AS outlet_name, CAST(o.bias AS VARCHAR(16)) AS bias,
                       (SELECT MIN(d.publisher_code) FROM ingest.dim_article d WHERE d.canonical_url = a.url)
                           AS collected_publisher,
                       (SELECT MIN(d.article_key) FROM ingest.dim_article d WHERE d.canonical_url = a.url)
                           AS collected_article
                FROM PUBLIC.fact_article a
                LEFT JOIN PUBLIC.dim_outlet o ON o.outlet_key = a.outlet_key
                ORDER BY a.story_key, a.article_key
                """, rs -> {
            Long outletKey = Rates.nullableLong(rs, "outlet_key");
            String domain = rs.getString("domain");
            String url = rs.getString("url");
            String outletName = rs.getString("outlet_name");
            Bias catalog = parse(rs.getString("bias"));
            String collected = rs.getString("collected_publisher");
            String identity = directory.identity(collected, url, domain, outletKey);
            Article article = new Article(url, domain);
            if (outletKey != null) {
                article.setOutlet(new Outlet(domain, outletName, catalog == null ? Bias.UNTRACKED : catalog));
            }
            article.setTitle(rs.getString("title"));
            PublicArticle row = new PublicArticle(
                    rs.getLong("article_key"),
                    rs.getLong("story_key"),
                    url,
                    domain,
                    rs.getString("title"),
                    Rates.instant(rs, "published_at"),
                    outletKey,
                    outletName,
                    catalog,
                    collected,
                    Rates.nullableLong(rs, "collected_article"),
                    identity,
                    directory.name(identity, outletName, domain),
                    article);
            articlesByStory.computeIfAbsent(row.storyKey(), ignored -> new ArrayList<>()).add(row);
        });

        List<EventRow> events = jdbc.query("""
                SELECT event_key, story_key, core_article_key, core_headline, title_override, opened_at
                FROM cluster.dim_event
                ORDER BY event_key
                """, (rs, row) -> new EventRow(
                rs.getLong("event_key"),
                Rates.nullableLong(rs, "story_key"),
                rs.getLong("core_article_key"),
                rs.getString("core_headline"),
                rs.getString("title_override"),
                Rates.instant(rs, "opened_at")));

        Map<Long, Instant> lastDecision = new HashMap<>();
        jdbc.query("""
                SELECT event_key, MAX(occurred_at) AS last_at
                FROM cluster.fact_audit
                WHERE event_key IS NOT NULL
                GROUP BY event_key
                """, rs -> {
            lastDecision.put(rs.getLong("event_key"), Rates.instant(rs, "last_at"));
        });

        Map<Long, MemberCounts> members = new HashMap<>();
        jdbc.query("""
                SELECT m.event_key, m.state, CASE WHEN m.duplicate_of IS NULL THEN 0 ELSE 1 END AS copy,
                       a.publisher_code, COUNT(*) AS n
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.event_key IS NOT NULL
                GROUP BY m.event_key, m.state, CASE WHEN m.duplicate_of IS NULL THEN 0 ELSE 1 END, a.publisher_code
                """, rs -> {
            MemberCounts counts = members.computeIfAbsent(rs.getLong("event_key"), ignored -> new MemberCounts());
            String state = rs.getString("state");
            int n = rs.getInt("n");
            String publisher = rs.getString("publisher_code");
            boolean copy = rs.getInt("copy") == 1;
            switch (state) {
                case "APPROVED" -> {
                    if (copy) {
                        counts.copies += n;
                    } else {
                        counts.grouped += n;
                        counts.groupedPublishers.add(publisher);
                    }
                    counts.publishers.add(publisher);
                }
                case "PENDING" -> {
                    counts.waiting += n;
                    counts.publishers.add(publisher);
                }
                default -> counts.leftOut += n;
            }
        });

        Map<Long, Integer> mistakes = new HashMap<>();
        for (GroupingSignals.Mistake mistake : signals.possibleMistakes()) {
            mistakes.merge(mistake.eventKey(), 1, Integer::sum);
        }

        Map<Long, Instant> changedStory = new HashMap<>();
        Map<Long, Instant> changedEvent = new HashMap<>();
        jdbc.query("""
                SELECT story_keys, event_keys, occurred_at FROM cluster.fact_admin_action
                """, rs -> {
            Instant at = Rates.instant(rs, "occurred_at");
            for (Long key : keys(rs.getString("story_keys"))) {
                changedStory.merge(key, at, ManagementIndex::latest);
            }
            for (Long key : keys(rs.getString("event_keys"))) {
                changedEvent.merge(key, at, ManagementIndex::latest);
            }
        });

        List<Entry> entries = new ArrayList<>(stories.size() + events.size());
        Map<Long, EventRow> eventByStory = new HashMap<>();
        for (EventRow event : events) {
            if (event.storyKey() != null && stories.containsKey(event.storyKey())) {
                eventByStory.putIfAbsent(event.storyKey(), event);
            }
        }
        for (StoryRow story : stories.values()) {
            EventRow event = eventByStory.get(story.key());
            List<PublicArticle> articles = articlesByStory.getOrDefault(story.key(), List.of());
            MemberCounts counts = event == null ? MemberCounts.EMPTY : members.getOrDefault(event.key(), MemberCounts.EMPTY);
            String status = story.hiddenAt() != null ? "HIDDEN"
                    : "MANUAL".equals(story.origin()) || !articles.isEmpty() ? "PUBLISHED" : "NOT_PUBLISHED";
            Instant updated = latest(story.createdAt(), event == null ? null : lastDecision.get(event.key()));
            updated = latest(updated, changedStory.get(story.key()));
            updated = latest(updated, event == null ? null : changedEvent.get(event.key()));
            Set<String> sources = new LinkedHashSet<>();
            Set<String> codes = new LinkedHashSet<>(counts.publishers);
            for (PublicArticle article : articles) {
                sources.add(article.identity());
                if (SourceIdentity.Directory.isPublisher(article.identity())) {
                    codes.add(article.identity());
                }
            }
            List<Article> plain = articles.stream().map(PublicArticle::article).toList();
            entries.add(new Entry(
                    Refs.story(story.key()),
                    story.key(),
                    event == null ? null : event.key(),
                    story.title(),
                    "MANUAL".equals(story.origin()) ? "MANUAL" : "CLUSTERED",
                    status,
                    story.createdAt(),
                    updated,
                    List.copyOf(articles),
                    articles.size(),
                    sources.size(),
                    counts.waiting,
                    counts.grouped,
                    mistakes.getOrDefault(event == null ? -1L : event.key(), 0),
                    Set.copyOf(codes),
                    bias.compute(plain, proposed),
                    searchText(story.title(), articles)));
        }
        for (EventRow event : events) {
            if (event.storyKey() != null && stories.containsKey(event.storyKey())) {
                continue;
            }
            MemberCounts counts = members.getOrDefault(event.key(), MemberCounts.EMPTY);
            String headline = event.titleOverride() == null || event.titleOverride().isBlank()
                    ? event.coreHeadline() : event.titleOverride();
            Instant updated = latest(event.openedAt(), lastDecision.get(event.key()));
            updated = latest(updated, changedEvent.get(event.key()));
            entries.add(new Entry(
                    Refs.event(event.key()),
                    null,
                    event.key(),
                    headline,
                    "CLUSTERED",
                    "NOT_PUBLISHED",
                    event.openedAt(),
                    updated,
                    List.of(),
                    counts.grouped,
                    counts.groupedPublishers.size(),
                    counts.waiting,
                    counts.grouped,
                    mistakes.getOrDefault(event.key(), 0),
                    Set.copyOf(counts.publishers),
                    bias.compute(List.of(), proposed),
                    headline == null ? "" : headline.toLowerCase(Locale.ROOT)));
        }
        return new Snapshot(now, List.copyOf(entries), proposed, outlets, directory, coverage);
    }

    private Map<String, OutletRow> outlets() {
        Map<String, OutletRow> outlets = new HashMap<>();
        jdbc.query("""
                SELECT outlet_key, LOWER(domain) AS domain, name, CAST(bias AS VARCHAR(16)) AS bias
                FROM PUBLIC.dim_outlet
                """, rs -> {
            outlets.put(rs.getString("domain"), new OutletRow(
                    rs.getLong("outlet_key"), rs.getString("domain"), rs.getString("name"), parse(rs.getString("bias"))));
        });
        return Map.copyOf(outlets);
    }

    private static String searchText(String title, List<PublicArticle> articles) {
        StringBuilder text = new StringBuilder(title == null ? "" : title);
        for (PublicArticle article : articles) {
            if (article.title() != null) {
                text.append('\n').append(article.title());
            }
            text.append('\n').append(article.sourceName());
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }

    private static List<Long> keys(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Long> keys = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && trimmed.length() < 19 && trimmed.chars().allMatch(Character::isDigit)) {
                keys.add(Long.parseLong(trimmed));
            }
        }
        return keys;
    }

    static Instant latest(Instant left, Instant right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isAfter(right) ? left : right;
    }

    static Bias parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Bias.valueOf(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** A catalog outlet. */
    public record OutletRow(long key, String domain, String name, Bias bias) {
    }

    /** One article on a public story, with the news source it counts for. */
    public record PublicArticle(
            long publicArticleId,
            long storyKey,
            String url,
            String domain,
            String title,
            Instant publishedAt,
            Long outletKey,
            String outletName,
            Bias catalogBias,
            String collectedPublisher,
            Long collectedArticleKey,
            String identity,
            String sourceName,
            Article article) {
    }

    /**
     * A story, or a group with no public story. {@code articleCount} counts public articles, or grouped
     * articles for a group that has no story. {@code possibleMistakes} counts flagged automatic members.
     */
    public record Entry(
            String ref,
            Long storyKey,
            Long eventKey,
            String headline,
            String origin,
            String status,
            Instant createdAt,
            Instant updatedAt,
            List<PublicArticle> articles,
            int articleCount,
            int sourceCount,
            int waitingCount,
            int groupedCount,
            int possibleMistakes,
            Set<String> sourceCodes,
            BiasDistributionDto coverage,
            String searchText) {

        public boolean published() {
            return "PUBLISHED".equals(status);
        }

        public List<CoverageCalculator.Item> items() {
            List<CoverageCalculator.Item> items = new ArrayList<>(articles.size());
            for (PublicArticle article : articles) {
                items.add(new CoverageCalculator.Item(article.article(), article.identity(), article.sourceName()));
            }
            return items;
        }
    }

    /** Every entry, with lookups and the inputs coverage needs. Immutable once built. */
    public static final class Snapshot {

        private final Instant builtAt;
        private final List<Entry> entries;
        private final Map<String, Entry> byRef = new HashMap<>();
        private final Map<Long, Entry> byStory = new HashMap<>();
        private final Map<Long, Entry> byEvent = new HashMap<>();
        private final Map<String, PublicArticle> publicByUrl = new HashMap<>();
        private final Map<String, Bias> proposals;
        private final Map<String, OutletRow> outlets;
        private final SourceIdentity.Directory directory;
        private final CoverageCalculator coverage;
        private volatile com.newsrater.dto.ManagementCoverageDto site;

        Snapshot(Instant builtAt, List<Entry> entries, Map<String, Bias> proposals, Map<String, OutletRow> outlets,
                 SourceIdentity.Directory directory, CoverageCalculator coverage) {
            this.builtAt = builtAt;
            this.entries = entries;
            this.proposals = proposals == null ? Map.of() : proposals;
            this.outlets = outlets;
            this.directory = directory;
            this.coverage = coverage;
            for (Entry entry : entries) {
                byRef.put(entry.ref(), entry);
                if (entry.storyKey() != null) {
                    byStory.put(entry.storyKey(), entry);
                }
                if (entry.eventKey() != null) {
                    byEvent.putIfAbsent(entry.eventKey(), entry);
                }
                for (PublicArticle article : entry.articles()) {
                    publicByUrl.putIfAbsent(article.url(), article);
                }
            }
        }

        /** The news source name of an article: the public article's source, else the website's publisher. */
        public String sourceName(Article article) {
            PublicArticle shown = article.getUrl() == null ? null : publicByUrl.get(article.getUrl());
            if (shown != null) {
                return shown.sourceName();
            }
            String identity = directory.identity(null, article.getUrl(), article.getDomain(), null);
            String outletName = article.getOutlet() == null ? null : article.getOutlet().getName();
            return directory.name(identity, outletName, article.getDomain());
        }

        public Instant builtAt() {
            return builtAt;
        }

        public List<Entry> entries() {
            return entries;
        }

        public Entry byRef(String ref) {
            Refs.Ref parsed = Refs.parse(ref);
            if (parsed == null) {
                return null;
            }
            return parsed.story() ? byStory.get(parsed.key()) : byEvent.get(parsed.key());
        }

        public Entry byStory(Long storyKey) {
            return storyKey == null ? null : byStory.get(storyKey);
        }

        public Entry byEvent(Long eventKey) {
            return eventKey == null ? null : byEvent.get(eventKey);
        }

        public Map<String, Bias> proposals() {
            return proposals;
        }

        public SourceIdentity.Directory directory() {
            return directory;
        }

        /** The catalog outlet for a URL: the full host first, then the registrable domain (OutletMatcher order). */
        public OutletRow outletFor(String url) {
            String host = url == null ? null : DomainUtil.publisherHost(url);
            if (host == null) {
                return null;
            }
            OutletRow exact = outlets.get(host);
            if (exact != null) {
                return exact;
            }
            String registrable = DomainUtil.registrableDomain(url);
            return registrable == null || registrable.equals(host) ? null : outlets.get(registrable);
        }

        /** A transient public-shaped article for a collected URL, the way {@code StoryService.syncClustered} builds one. */
        public Article articleFor(String url, String headline) {
            String domain = url == null ? "unknown" : DomainUtil.registrableDomain(url);
            if (domain == null) {
                domain = url == null ? "unknown" : DomainUtil.publisherHost(url);
            }
            Article article = new Article(url, domain == null ? "unknown" : domain);
            OutletRow outlet = outletFor(url);
            if (outlet != null) {
                article.setOutlet(new Outlet(outlet.domain(), outlet.name(),
                        outlet.bias() == null ? Bias.UNTRACKED : outlet.bias()));
            }
            article.setTitle(headline);
            return article;
        }

        public List<Entry> published() {
            return entries.stream().filter(Entry::published).toList();
        }

        /** Political coverage over every public article on a published story. */
        public com.newsrater.dto.ManagementCoverageDto siteCoverage() {
            com.newsrater.dto.ManagementCoverageDto value = site;
            if (value == null) {
                List<CoverageCalculator.Item> items = new ArrayList<>();
                for (Entry entry : entries) {
                    if (entry.published()) {
                        items.addAll(entry.items());
                    }
                }
                value = coverage.coverage(items, proposals);
                site = value;
            }
            return value;
        }

        public com.newsrater.dto.ManagementCoverageDto coverage(Entry entry) {
            return coverage.coverage(entry.items(), proposals);
        }

        public List<Entry> sorted(java.util.Comparator<Entry> order) {
            List<Entry> copy = new ArrayList<>(entries);
            copy.sort(order);
            return Collections.unmodifiableList(copy);
        }
    }

    private record StoryRow(long key, String title, String origin, Instant createdAt, Instant hiddenAt) {
    }

    private record EventRow(
            long key, Long storyKey, long coreArticleKey, String coreHeadline, String titleOverride, Instant openedAt) {
    }

    private static final class MemberCounts {
        static final MemberCounts EMPTY = new MemberCounts();
        int grouped;
        int copies;
        int waiting;
        int leftOut;
        final Set<String> publishers = new LinkedHashSet<>();
        final Set<String> groupedPublishers = new LinkedHashSet<>();
    }
}
