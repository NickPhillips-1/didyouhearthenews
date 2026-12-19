package com.newsrater.management;

import com.newsrater.cluster.AlgorithmVersion;
import com.newsrater.cluster.Embedder;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementChangeDto;
import com.newsrater.dto.ManagementDecisionDto;
import com.newsrater.dto.ManagementEvidenceDto;
import com.newsrater.dto.ManagementStoryActionsDto;
import com.newsrater.dto.ManagementStoryArticleDto;
import com.newsrater.dto.ManagementStoryCountsDto;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementStoryDetailDto;
import com.newsrater.dto.ManagementStoryDevelopmentDto;
import com.newsrater.dto.ManagementStoryPageDto;
import com.newsrater.dto.ManagementStoryRowDto;
import com.newsrater.dto.ManagementSuggestionDto;
import com.newsrater.dto.ManagementTechnicalDto;
import com.newsrater.dto.ManagementThresholdDto;
import com.newsrater.dto.StoryDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import com.newsrater.service.StoryService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** The Stories page: a server-side list over the index, and one story in full. Reads only. */
@Service
public class ManagementStoryService {

    static final Set<String> FILTERS = Set.of(
            "all", "published", "front_page", "hidden", "not_published", "waiting_for_review",
            "single_article", "multi_article", "multi_source", "possible_mistakes", "recently_updated");
    static final Set<String> SORTS = Set.of("updated", "created", "articles", "sources", "waiting");
    static final Set<String> DEVELOPMENT_METRICS = Set.of("articles", "sources", "coverage", "confidence");
    static final Set<String> DEVELOPMENT_RANGES = Set.of("1h", "24h", "7d", "all");
    static final int MAX_SIZE = 100;

    private final ManagementIndex index;
    private final StoryMembers members;
    private final StoryService stories;
    private final BiasDistributionService bias;
    private final GroupingSignals signals;
    private final AlgorithmVersion version;
    private final FeatureFlags flags;
    private final JdbcTemplate jdbc;

    public ManagementStoryService(
            ManagementIndex index,
            StoryMembers members,
            StoryService stories,
            BiasDistributionService bias,
            GroupingSignals signals,
            AlgorithmVersion version,
            FeatureFlags flags,
            JdbcTemplate jdbc) {
        this.index = index;
        this.members = members;
        this.stories = stories;
        this.bias = bias;
        this.signals = signals;
        this.version = version;
        this.flags = flags;
        this.jdbc = jdbc;
    }

    public ManagementStoryPageDto page(StoryQuery query) {
        String filter = query.filter() == null || query.filter().isBlank() ? "all" : query.filter();
        if (!FILTERS.contains(filter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown filter.");
        }
        String sort = query.sort() == null || query.sort().isBlank() ? "updated" : query.sort();
        if (!SORTS.contains(sort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown sort.");
        }
        int size = query.size() <= 0 ? 25 : Math.min(query.size(), MAX_SIZE);
        int page = Math.max(0, query.page());
        Instant now = Instant.now();
        ManagementIndex.Snapshot snapshot = index.snapshot();

        Predicate<ManagementIndex.Entry> scope = entry -> inScope(entry, query);
        List<ManagementIndex.Entry> scoped = snapshot.entries().stream().filter(scope).toList();
        ManagementStoryCountsDto counts = counts(scoped, now);

        String needle = query.q() == null ? null : query.q().trim().toLowerCase(Locale.ROOT);
        List<ManagementIndex.Entry> matched = scoped.stream()
                .filter(entry -> matches(entry, filter, query.ids(), now))
                .filter(entry -> needle == null || needle.isEmpty() || matchesQuery(entry, needle))
                .sorted(order(sort, !"asc".equalsIgnoreCase(query.order())))
                .toList();
        int fromIndex = Math.min(matched.size(), page * size);
        int toIndex = Math.min(matched.size(), fromIndex + size);
        List<ManagementStoryRowDto> items = matched.subList(fromIndex, toIndex).stream().map(ManagementStoryService::row).toList();
        return new ManagementStoryPageDto(items, page, size, matched.size(), counts);
    }

    public ManagementStoryDetailDto detail(String ref) {
        ManagementIndex.Snapshot snapshot = index.snapshot();
        ManagementIndex.Entry entry = resolve(snapshot, ref);
        if (entry == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Story not found");
        }
        StoryDto publicStory = entry.storyKey() == null ? null : stories.get(entry.storyKey()).orElse(null);
        List<StoryMembers.Member> grouped = entry.eventKey() == null ? List.of() : members.ofEvent(entry.eventKey());
        List<Long> articleKeys = grouped.stream().map(StoryMembers.Member::articleKey).toList();
        Map<Long, StoryMembers.History> histories = members.history(articleKeys);
        Map<Long, StoryMembers.Trace> traces = members.traces(articleKeys);
        List<ManagementStoryArticleDto> articles = articles(snapshot, entry, grouped, histories);
        ManagementEvidenceDto evidence = evidence(entry, grouped, histories, traces);
        return new ManagementStoryDetailDto(
                row(entry),
                publicStory,
                snapshot.coverage(entry),
                articles,
                evidence,
                suggestions(snapshot, entry, grouped),
                history(entry),
                actions(entry));
    }

    /** An {@code e} ref whose group has a story answers that story. */
    static ManagementIndex.Entry resolve(ManagementIndex.Snapshot snapshot, String ref) {
        ManagementIndex.Entry entry = snapshot.byRef(ref);
        if (entry == null) {
            return null;
        }
        if (entry.storyKey() == null && entry.eventKey() != null) {
            ManagementIndex.Entry story = snapshot.byEvent(entry.eventKey());
            return story == null ? entry : story;
        }
        return entry;
    }

    static ManagementStoryRowDto row(ManagementIndex.Entry entry) {
        return new ManagementStoryRowDto(
                entry.ref(),
                entry.storyKey(),
                entry.eventKey(),
                entry.headline() == null ? "" : entry.headline(),
                entry.origin(),
                entry.status(),
                entry.articleCount(),
                entry.sourceCount(),
                entry.waitingCount(),
                entry.coverage(),
                Rates.iso(entry.createdAt()),
                Rates.iso(entry.updatedAt()),
                entry.possibleMistakes() > 0,
                CoverageShares.percent(entry.coverage().left(), entry.coverage().trackedTotal()),
                CoverageShares.percent(entry.coverage().center(), entry.coverage().trackedTotal()),
                CoverageShares.percent(entry.coverage().right(), entry.coverage().trackedTotal()));
    }

    private static boolean inScope(ManagementIndex.Entry entry, StoryQuery query) {
        if (query.from() != null && (entry.updatedAt() == null || entry.updatedAt().isBefore(query.from()))) {
            return false;
        }
        if (query.to() != null && (entry.updatedAt() == null || !entry.updatedAt().isBefore(query.to()))) {
            return false;
        }
        if (query.source() != null && !query.source().isBlank()) {
            return entry.sourceCodes().contains(query.source().trim());
        }
        return true;
    }

    static boolean matches(ManagementIndex.Entry entry, String filter, Set<Long> ids, Instant now) {
        return switch (filter) {
            case "published" -> entry.published();
            case "front_page" -> ids != null && entry.storyKey() != null && ids.contains(entry.storyKey())
                    && entry.published();
            case "hidden" -> "HIDDEN".equals(entry.status());
            case "not_published" -> "NOT_PUBLISHED".equals(entry.status());
            case "waiting_for_review" -> entry.waitingCount() > 0;
            case "single_article" -> entry.published() && entry.articleCount() == 1;
            case "multi_article" -> entry.published() && entry.articleCount() >= 2;
            case "multi_source" -> entry.published() && entry.sourceCount() >= 2;
            case "possible_mistakes" -> entry.possibleMistakes() > 0;
            case "recently_updated" -> entry.updatedAt() != null
                    && !entry.updatedAt().isBefore(now.minus(Duration.ofHours(24)));
            default -> true;
        };
    }

    /** Headline, article title, and news source are in the index text. A story id or ref matches exactly. */
    static boolean matchesQuery(ManagementIndex.Entry entry, String needle) {
        if (entry.searchText().contains(needle)) {
            return true;
        }
        if (entry.ref() != null && entry.ref().toLowerCase(Locale.ROOT).equals(needle)) {
            return true;
        }
        return entry.storyKey() != null && Long.toString(entry.storyKey()).equals(needle);
    }

    /**
     * Points come from {@code cluster.fact_audit} (articles and news sources) and
     * {@code cluster.fact_distribution} (political coverage). Nothing is interpolated.
     */
    public ManagementStoryDevelopmentDto development(String ref, String metric, String range) {
        String chosen = metric == null || metric.isBlank() ? "articles" : metric;
        if (!DEVELOPMENT_METRICS.contains(chosen)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        }
        String window = range == null || range.isBlank() ? "all" : range;
        if (!DEVELOPMENT_RANGES.contains(window)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        ManagementIndex.Entry entry = resolve(index.snapshot(), ref);
        if (entry == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Story not found");
        }
        if ("confidence".equals(chosen)) {
            return unavailable(chosen, window, "NO_CONFIDENCE", "SCORE");
        }
        if (entry.eventKey() == null) {
            return unavailable(chosen, window, "NO_HISTORY", "coverage".equals(chosen) ? "RATIO" : "COUNT");
        }
        Instant cutoff = cutoff(window, Instant.now());
        return switch (chosen) {
            case "sources" -> sources(entry.eventKey(), window, cutoff);
            case "coverage" -> coverage(entry.eventKey(), window, cutoff);
            default -> articles(entry.eventKey(), window, cutoff);
        };
    }

    private ManagementStoryDevelopmentDto articles(long eventKey, String range, Instant cutoff) {
        List<Instant> times = jdbc.query("""
                SELECT occurred_at FROM cluster.fact_audit
                WHERE event_key = ? AND action IN ('CREATE', 'ASSIGN', 'DEDUPE')
                ORDER BY occurred_at, audit_key
                """, (rs, row) -> Rates.instant(rs, "occurred_at"), eventKey);
        return window("articles", range, cutoff, "COUNT", runningCount(times), List.of(), List.of(), List.of());
    }

    private ManagementStoryDevelopmentDto sources(long eventKey, String range, Instant cutoff) {
        List<SourceHit> hits = jdbc.query("""
                SELECT a.occurred_at,
                       (SELECT MIN(f.publisher_code) FROM cluster.fact_feature f
                         WHERE f.article_key = a.article_key) AS publisher_code
                FROM cluster.fact_audit a
                WHERE a.event_key = ? AND a.action IN ('CREATE', 'ASSIGN', 'DEDUPE')
                ORDER BY a.occurred_at, a.audit_key
                """, (rs, row) -> new SourceHit(Rates.instant(rs, "occurred_at"), rs.getString("publisher_code")), eventKey);
        List<ManagementPointDto> series = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (SourceHit hit : hits) {
            if (hit.at() == null || hit.publisher() == null || hit.publisher().isBlank()) {
                continue;
            }
            seen.add(hit.publisher());
            series.add(point(hit.at(), seen.size()));
        }
        return window("sources", range, cutoff, "COUNT", series, List.of(), List.of(), List.of());
    }

    private ManagementStoryDevelopmentDto coverage(long eventKey, String range, Instant cutoff) {
        List<CoverageHit> hits = jdbc.query("""
                SELECT occurred_at, left_count, lean_left_count, center_count, lean_right_count, right_count
                FROM cluster.fact_distribution
                WHERE event_key = ?
                ORDER BY occurred_at, distribution_key
                """, (rs, row) -> new CoverageHit(
                Rates.instant(rs, "occurred_at"),
                rs.getInt("left_count") + rs.getInt("lean_left_count"),
                rs.getInt("center_count"),
                rs.getInt("lean_right_count") + rs.getInt("right_count")), eventKey);
        List<ManagementPointDto> left = new ArrayList<>();
        List<ManagementPointDto> center = new ArrayList<>();
        List<ManagementPointDto> right = new ArrayList<>();
        for (CoverageHit hit : hits) {
            int tracked = hit.left() + hit.center() + hit.right();
            if (hit.at() == null || tracked <= 0) {
                continue;
            }
            left.add(ratioPoint(hit.at(), CoverageShares.ratio(hit.left(), tracked)));
            center.add(ratioPoint(hit.at(), CoverageShares.ratio(hit.center(), tracked)));
            right.add(ratioPoint(hit.at(), CoverageShares.ratio(hit.right(), tracked)));
        }
        return window("coverage", range, cutoff, "RATIO", List.of(), left, center, right);
    }

    private static ManagementStoryDevelopmentDto window(
            String metric, String range, Instant cutoff, String unit,
            List<ManagementPointDto> series,
            List<ManagementPointDto> left,
            List<ManagementPointDto> center,
            List<ManagementPointDto> right) {
        boolean recorded = !series.isEmpty() || !left.isEmpty() || !center.isEmpty() || !right.isEmpty();
        if (!recorded) {
            return unavailable(metric, range, "NO_HISTORY", unit);
        }
        List<ManagementPointDto> seriesWindow = after(series, cutoff);
        List<ManagementPointDto> leftWindow = after(left, cutoff);
        List<ManagementPointDto> centerWindow = after(center, cutoff);
        List<ManagementPointDto> rightWindow = after(right, cutoff);
        boolean inRange = !seriesWindow.isEmpty() || !leftWindow.isEmpty() || !centerWindow.isEmpty() || !rightWindow.isEmpty();
        if (!inRange) {
            return unavailable(metric, range, "NONE_IN_RANGE", unit);
        }
        return new ManagementStoryDevelopmentDto(
                metric, range, true, null, unit, seriesWindow, leftWindow, centerWindow, rightWindow);
    }

    private static ManagementStoryDevelopmentDto unavailable(String metric, String range, String reason, String unit) {
        return new ManagementStoryDevelopmentDto(metric, range, false, reason, unit, List.of(), List.of(), List.of(), List.of());
    }

    private static List<ManagementPointDto> runningCount(List<Instant> times) {
        List<ManagementPointDto> series = new ArrayList<>();
        int count = 0;
        for (Instant at : times) {
            if (at == null) {
                continue;
            }
            count++;
            series.add(point(at, count));
        }
        return series;
    }

    private static ManagementPointDto point(Instant at, int count) {
        return new ManagementPointDto(Rates.iso(at), (double) count, null, null, true);
    }

    /** Stored integer percent, as a ratio. Zero is a real share when anything was rated. */
    private static ManagementPointDto ratioPoint(Instant at, Double ratio) {
        return new ManagementPointDto(Rates.iso(at), Rates.finite(ratio), null, null, true);
    }

    private static List<ManagementPointDto> after(List<ManagementPointDto> points, Instant cutoff) {
        if (cutoff == null) {
            return points;
        }
        List<ManagementPointDto> kept = new ArrayList<>();
        for (ManagementPointDto point : points) {
            Instant at = point.at() == null ? null : Instant.parse(point.at());
            if (at != null && !at.isBefore(cutoff)) {
                kept.add(point);
            }
        }
        return kept;
    }

    private static Instant cutoff(String range, Instant now) {
        return switch (range) {
            case "1h" -> now.minus(Duration.ofHours(1));
            case "24h" -> now.minus(Duration.ofHours(24));
            case "7d" -> now.minus(Duration.ofDays(7));
            default -> null;
        };
    }

    private record SourceHit(Instant at, String publisher) {
    }

    private record CoverageHit(Instant at, int left, int center, int right) {
    }

    static ManagementStoryCountsDto counts(List<ManagementIndex.Entry> entries, Instant now) {
        long published = 0;
        long hidden = 0;
        long notPublished = 0;
        long waiting = 0;
        long single = 0;
        long multi = 0;
        long multiSource = 0;
        long mistakes = 0;
        long recent = 0;
        Instant dayAgo = now.minus(Duration.ofHours(24));
        for (ManagementIndex.Entry entry : entries) {
            switch (entry.status()) {
                case "PUBLISHED" -> published++;
                case "HIDDEN" -> hidden++;
                default -> notPublished++;
            }
            if (entry.waitingCount() > 0) {
                waiting++;
            }
            if (entry.published() && entry.articleCount() == 1) {
                single++;
            }
            if (entry.published() && entry.articleCount() >= 2) {
                multi++;
            }
            if (entry.published() && entry.sourceCount() >= 2) {
                multiSource++;
            }
            if (entry.possibleMistakes() > 0) {
                mistakes++;
            }
            if (entry.updatedAt() != null && !entry.updatedAt().isBefore(dayAgo)) {
                recent++;
            }
        }
        return new ManagementStoryCountsDto(
                entries.size(), published, hidden, notPublished, waiting, single, multi, multiSource, mistakes, recent);
    }

    private static Comparator<ManagementIndex.Entry> order(String sort, boolean descending) {
        Comparator<ManagementIndex.Entry> primary = switch (sort) {
            case "created" -> Comparator.comparing(ManagementIndex.Entry::createdAt,
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            case "articles" -> Comparator.comparingInt(ManagementIndex.Entry::articleCount);
            case "sources" -> Comparator.comparingInt(ManagementIndex.Entry::sourceCount);
            case "waiting" -> Comparator.comparingInt(ManagementIndex.Entry::waitingCount);
            default -> Comparator.comparing(ManagementIndex.Entry::updatedAt,
                    Comparator.nullsFirst(Comparator.naturalOrder()));
        };
        if (descending) {
            primary = primary.reversed();
        }
        return primary
                .thenComparing(ManagementIndex.Entry::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ManagementIndex.Entry::ref);
    }

    private List<ManagementStoryArticleDto> articles(
            ManagementIndex.Snapshot snapshot,
            ManagementIndex.Entry entry,
            List<StoryMembers.Member> grouped,
            Map<Long, StoryMembers.History> histories) {
        List<ManagementStoryArticleDto> articles = new ArrayList<>();
        Map<String, ManagementIndex.PublicArticle> publicByUrl = new HashMap<>();
        for (ManagementIndex.PublicArticle article : entry.articles()) {
            publicByUrl.putIfAbsent(article.url(), article);
        }
        Map<String, Bias> proposals = snapshot.proposals();
        boolean readable = entry.published();
        Set<String> placedUrls = new HashSet<>();
        Set<String> coreObject = core(grouped).map(StoryMembers.Features::objectTokens).orElse(Set.of());
        for (StoryMembers.Member member : grouped) {
            ManagementIndex.PublicArticle shown = member.url() == null ? null : publicByUrl.get(member.url());
            if (shown != null) {
                placedUrls.add(member.url());
            }
            Article article = shown != null ? shown.article() : snapshot.articleFor(member.url(), member.headline());
            Bias lean = bias.countedBias(article, proposals);
            StoryMembers.History history = histories.get(member.articleKey());
            articles.add(new ManagementStoryArticleDto(
                    member.articleKey(),
                    member.membershipKey(),
                    shown == null ? null : shown.publicArticleId(),
                    member.headline() == null ? "" : member.headline(),
                    member.url(),
                    member.publisherCode(),
                    member.sourceName() == null ? "" : member.sourceName(),
                    article.getDomain(),
                    Rates.iso(member.publishedAt()),
                    Rates.iso(member.collectedAt()),
                    lean == null ? null : lean.name(),
                    leanSource(article, lean),
                    state(member),
                    readable && shown != null,
                    member.duplicateOf() != null,
                    history == null ? null : history.decision(),
                    history != null && history.decision() != null,
                    history == null ? null : Rates.iso(history.decidedAt()),
                    reason(member, history),
                    shared(member, coreObject),
                    entry.ref()));
        }
        for (ManagementIndex.PublicArticle shown : entry.articles()) {
            if (placedUrls.contains(shown.url())) {
                continue;
            }
            Bias lean = bias.countedBias(shown.article(), proposals);
            articles.add(new ManagementStoryArticleDto(
                    shown.collectedArticleKey(),
                    null,
                    shown.publicArticleId(),
                    shown.title() == null ? "" : shown.title(),
                    shown.url(),
                    SourceIdentity.Directory.isPublisher(shown.identity()) ? shown.identity() : null,
                    shown.sourceName() == null ? "" : shown.sourceName(),
                    shown.domain(),
                    Rates.iso(shown.publishedAt()),
                    null,
                    lean == null ? null : lean.name(),
                    leanSource(shown.article(), lean),
                    "MANUAL".equals(entry.origin()) ? "PASTED" : "GROUPED",
                    readable,
                    false,
                    null,
                    false,
                    null,
                    "MANUAL".equals(entry.origin()) ? "PASTED" : "NOT_PROCESSED",
                    List.of(),
                    entry.ref()));
        }
        return articles;
    }

    static String leanSource(Article article, Bias lean) {
        if (lean == null) {
            return null;
        }
        Bias catalog = article.bias();
        return catalog != null && catalog.side() != null ? "CATALOG" : "PROPOSAL";
    }

    static String state(StoryMembers.Member member) {
        return switch (member.state()) {
            case "APPROVED" -> "GROUPED";
            case "PENDING" -> "WAITING";
            default -> "REJECTED";
        };
    }

    /** Why the article is here, from the stored decision and the newest administrator action. */
    static String reason(StoryMembers.Member member, StoryMembers.History history) {
        if ("UNPUBLISHABLE".equals(member.state())) {
            return "NOT_PROCESSED";
        }
        if ("REJECTED".equals(member.state())) {
            return "REJECTED_BY_ADMIN";
        }
        if ("PENDING".equals(member.state())) {
            return held(member.veto());
        }
        if (member.duplicateOf() != null && member.automatic()) {
            return "DUPLICATE_COPY";
        }
        if (!member.automatic()) {
            String human = history == null ? null : history.humanAction();
            if ("APPROVE".equals(human)) {
                return "APPROVED_BY_ADMIN";
            }
            if ("SPLIT".equals(human)) {
                return "SEPARATED_BY_ADMIN";
            }
            if ("REASSIGN".equals(human)) {
                return history.decision() == null ? "ADDED_BY_ADMIN" : "MOVED_BY_ADMIN";
            }
            return "ADDED_BY_ADMIN";
        }
        String decision = history == null ? null : history.decision();
        if ("CREATE".equals(decision) || decision == null) {
            return "STARTED_STORY";
        }
        if ("DEDUPE".equals(decision)) {
            return "DUPLICATE_COPY";
        }
        double object = member.objectScore() == null ? 0 : member.objectScore();
        double lemma = member.lemmaScore() == null ? 0 : member.lemmaScore();
        if (object >= 1 && lemma >= 1) {
            return member.cosine() != null && member.cosine() >= 0.999 ? "IDENTICAL_HEADLINE" : "SAME_SUBJECT_AND_ACTION";
        }
        return lemma >= 1 ? "SAME_SUBJECT_AND_ACTION" : "SAME_SUBJECT";
    }

    static String held(String veto) {
        if (veto == null) {
            return "HELD_DIFFERENT_SUBJECT";
        }
        return switch (veto) {
            case "PLACE" -> "HELD_PLACE_CONFLICT";
            case "PERSON" -> "HELD_PERSON_ONLY";
            case "ACTION" -> "HELD_DIFFERENT_ACTION";
            default -> "HELD_DIFFERENT_SUBJECT";
        };
    }

    static String reviewReason(String veto) {
        if (veto == null) {
            return "DIFFERENT_SUBJECT";
        }
        return switch (veto) {
            case "PLACE" -> "PLACE_CONFLICT";
            case "PERSON" -> "PERSON_ONLY";
            case "ACTION" -> "DIFFERENT_ACTION";
            default -> "DIFFERENT_SUBJECT";
        };
    }

    static List<String> shared(StoryMembers.Member member, Set<String> coreObject) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        if (member.sharedEntities() != null && !member.sharedEntities().isBlank()) {
            for (String part : member.sharedEntities().split(",")) {
                if (!part.isBlank()) {
                    terms.add(part.trim());
                }
            }
        }
        if (member.features() != null) {
            for (String token : member.features().objectTokens()) {
                if (coreObject.contains(token)) {
                    terms.add(token);
                }
            }
        }
        return List.copyOf(terms);
    }

    private static java.util.Optional<StoryMembers.Features> core(List<StoryMembers.Member> grouped) {
        return grouped.stream()
                .filter(member -> "APPROVED".equals(member.state()) && member.features() != null)
                .map(StoryMembers.Member::features)
                .findFirst();
    }

    private ManagementEvidenceDto evidence(
            ManagementIndex.Entry entry,
            List<StoryMembers.Member> grouped,
            Map<Long, StoryMembers.History> histories,
            Map<Long, StoryMembers.Trace> traces) {
        List<ManagementDecisionDto> decisions = new ArrayList<>();
        for (StoryMembers.Member member : grouped) {
            decisions.add(decision(member, histories.get(member.articleKey()), traces.get(member.articleKey())));
        }
        ManagementTechnicalDto technical = new ManagementTechnicalDto(
                entry.eventKey(),
                eventVersion(grouped, histories),
                Embedder.VERSION,
                thresholds(),
                decisions);
        if ("MANUAL".equals(entry.origin())) {
            List<String> reasons = entry.articleCount() >= 2 ? List.of("PASTED_TOGETHER") : List.of("SINGLE_ARTICLE");
            return new ManagementEvidenceDto(null, "NONE", reasons, List.of(), List.of(), List.of(), List.of(),
                    null, false, null, null, null, technical);
        }
        List<StoryMembers.Member> together = grouped.stream()
                .filter(member -> "APPROVED".equals(member.state()))
                .toList();
        String coreHeadline = coreHeadline(entry);
        if (together.isEmpty()) {
            return new ManagementEvidenceDto(coreHeadline, "NONE", List.of(), List.of(), List.of(), List.of(),
                    List.of(), null, false, null, null, null, technical);
        }
        StoryMembers.Member core = together.get(0);
        List<StoryMembers.Member> others = together.subList(1, together.size());
        Set<String> subject = sharedWithCore(core, others, StoryMembers.Features::objectTokens);
        Set<String> people = sharedWithCore(core, others, StoryMembers.Features::people);
        Set<String> organizations = sharedWithCore(core, others, StoryMembers.Features::organizations);
        Set<String> places = sharedWithCore(core, others, StoryMembers.Features::places);
        String coreLemma = core.features() == null ? null : core.features().lemma();
        boolean sameAction = coreLemma != null && !others.isEmpty() && others.stream()
                .allMatch(member -> member.features() != null && coreLemma.equals(member.features().lemma()));
        Instant first = together.stream().map(StoryMembers.Member::publishedAt).filter(java.util.Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
        Instant last = together.stream().map(StoryMembers.Member::publishedAt).filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        Long span = first == null || last == null ? null : Duration.between(first, last).toMinutes();

        boolean anyTrace = false;
        boolean anyScores = false;
        boolean assigned = false;
        boolean identical = false;
        for (StoryMembers.Member member : others) {
            StoryMembers.Trace trace = traces.get(member.articleKey());
            StoryMembers.History history = histories.get(member.articleKey());
            if (trace != null) {
                anyTrace = true;
                assigned |= trace.assign();
                identical |= trace.identical();
            } else if (member.hasScores()) {
                anyScores = true;
                assigned |= history != null && "ASSIGN".equals(history.decision());
            }
            if (member.duplicateOf() != null) {
                identical = true;
            }
            if (member.features() != null && core.features() != null
                    && member.features().normalized().equals(core.features().normalized())) {
                identical = true;
            }
        }
        boolean features = together.stream().anyMatch(member -> member.features() != null);
        String source = anyTrace ? "TRACE" : anyScores ? "MEMBERSHIP" : features ? "FEATURES" : "NONE";
        List<String> reasons = new ArrayList<>();
        if (together.size() == 1) {
            reasons.add("SINGLE_ARTICLE");
        } else {
            if (assigned) {
                reasons.add("SAME_EVENT");
            }
            if (identical) {
                reasons.add("IDENTICAL_HEADLINES");
            }
            if (!people.isEmpty() || !organizations.isEmpty()) {
                reasons.add("SAME_PEOPLE_AND_ORGANIZATIONS");
            }
            if (!places.isEmpty()) {
                reasons.add("SAME_PLACE");
            }
            if (sameAction) {
                reasons.add("SAME_ACTION");
            }
            if (span != null && span <= Duration.ofHours(48).toMinutes()) {
                reasons.add("PUBLISHED_CLOSE_TOGETHER");
            }
        }
        return new ManagementEvidenceDto(
                coreHeadline,
                source,
                List.copyOf(reasons),
                List.copyOf(subject),
                List.copyOf(people),
                List.copyOf(organizations),
                List.copyOf(places),
                sameAction ? coreLemma : null,
                sameAction,
                Rates.iso(first),
                Rates.iso(last),
                span,
                technical);
    }

    private String coreHeadline(ManagementIndex.Entry entry) {
        if (entry.eventKey() == null) {
            return null;
        }
        List<String> rows = jdbc.queryForList(
                "SELECT core_headline FROM cluster.dim_event WHERE event_key = ?", String.class, entry.eventKey());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Set<String> sharedWithCore(
            StoryMembers.Member core,
            List<StoryMembers.Member> others,
            java.util.function.Function<StoryMembers.Features, Set<String>> field) {
        if (core.features() == null || others.isEmpty()) {
            return Set.of();
        }
        Set<String> union = new HashSet<>();
        for (StoryMembers.Member member : others) {
            if (member.features() != null) {
                union.addAll(field.apply(member.features()));
            }
        }
        LinkedHashSet<String> shared = new LinkedHashSet<>();
        for (String value : field.apply(core.features())) {
            if (union.contains(value)) {
                shared.add(value);
            }
        }
        return shared;
    }

    static ManagementDecisionDto decision(
            StoryMembers.Member member, StoryMembers.History history, StoryMembers.Trace trace) {
        boolean automatic = history != null && history.decision() != null;
        String source = trace != null ? "TRACE" : member.hasScores() ? "MEMBERSHIP"
                : member.features() != null ? "FEATURES" : "NONE";
        boolean scored = trace != null || member.hasScores();
        return new ManagementDecisionDto(
                member.articleKey(),
                member.headline() == null ? "" : member.headline(),
                history == null ? null : history.decision(),
                history == null ? null : Rates.iso(history.decidedAt()),
                automatic,
                trace != null ? trace.eventKey() : history == null ? null : history.decisionEvent,
                trace != null ? trace.veto() : member.automatic() ? member.veto() : null,
                trace != null ? trace.objectScore() : scored ? member.objectScore() : null,
                trace != null ? trace.cosine() : scored ? member.cosine() : null,
                trace != null ? trace.entityScore() : scored ? member.entityScore() : null,
                trace != null ? trace.timeScore() : scored ? member.timeScore() : null,
                trace != null ? trace.lemmaScore() : scored ? member.lemmaScore() : null,
                trace != null ? trace.placeScore() : scored ? member.placeScore() : null,
                trace == null ? null : trace.contentOverlap(),
                trace != null && trace.identical(),
                trace == null ? null : trace.elapsedMs(),
                trace == null ? 0 : trace.candidates(),
                trace != null && trace.version() != null ? trace.version() : history == null ? null : history.version(),
                source);
    }

    private String eventVersion(List<StoryMembers.Member> grouped, Map<Long, StoryMembers.History> histories) {
        for (StoryMembers.Member member : grouped) {
            StoryMembers.History history = histories.get(member.articleKey());
            if (history != null && "CREATE".equals(history.decision()) && history.version() != null) {
                return history.version();
            }
        }
        return grouped.isEmpty() ? null : version.id();
    }

    List<ManagementThresholdDto> thresholds() {
        List<ManagementThresholdDto> thresholds = new ArrayList<>();
        thresholds.add(new ManagementThresholdDto("ClusterEngine.VERSION", version.engineVersion()));
        version.thresholdValues().forEach((name, value) -> thresholds.add(new ManagementThresholdDto(name, value)));
        return thresholds;
    }

    private List<ManagementSuggestionDto> suggestions(
            ManagementIndex.Snapshot snapshot, ManagementIndex.Entry entry, List<StoryMembers.Member> grouped) {
        if (entry.eventKey() == null) {
            return List.of();
        }
        List<ManagementSuggestionDto> suggestions = new ArrayList<>();
        for (StoryMembers.Member member : grouped) {
            if ("PENDING".equals(member.state())) {
                suggestions.add(new ManagementSuggestionDto(
                        "MAY_BELONG",
                        member.articleKey(),
                        member.membershipKey(),
                        member.headline() == null ? "" : member.headline(),
                        member.sourceName() == null ? "" : member.sourceName(),
                        Rates.iso(member.publishedAt()),
                        reviewReason(member.veto()),
                        member.objectScore(),
                        member.cosine(),
                        null));
            }
        }
        Set<Long> here = new HashSet<>();
        grouped.forEach(member -> here.add(member.articleKey()));
        jdbc.query("""
                SELECT t.article_key, t.object_score, t.cosine, m.membership_key, m.event_key, m.state,
                       COALESCE(fa.headline, f.headline) AS headline,
                       COALESCE(f.published_at, fa.published_at) AS published_at,
                       COALESCE(p.name, a.publisher_code) AS source_name
                FROM cluster.fact_trace t
                JOIN ingest.dim_article a ON a.article_key = t.article_key
                LEFT JOIN cluster.fact_membership m ON m.article_key = t.article_key
                LEFT JOIN ingest.fact_article fa ON fa.article_key = t.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = t.article_key AND f.embedder_version = 'hashing-v1'
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE t.event_key = ? AND t.rank_no > 0 AND t.chosen = FALSE AND t.hold_match = TRUE
                ORDER BY t.object_score DESC, t.cosine DESC, t.trace_key
                FETCH FIRST 20 ROWS ONLY
                """, rs -> {
            long articleKey = rs.getLong("article_key");
            if (here.contains(articleKey) || suggestions.size() >= 25) {
                return;
            }
            here.add(articleKey);
            Long otherEvent = Rates.nullableLong(rs, "event_key");
            ManagementIndex.Entry other = snapshot.byEvent(otherEvent);
            suggestions.add(new ManagementSuggestionDto(
                    "MAY_BELONG",
                    articleKey,
                    Rates.nullableLong(rs, "membership_key"),
                    rs.getString("headline") == null ? "" : rs.getString("headline"),
                    rs.getString("source_name") == null ? "" : rs.getString("source_name"),
                    Rates.iso(Rates.instant(rs, "published_at")),
                    "SIMILAR_HEADLINES",
                    Rates.nullableDouble(rs, "object_score"),
                    Rates.nullableDouble(rs, "cosine"),
                    other == null ? null : other.ref()));
        }, entry.eventKey());
        for (GroupingSignals.Mistake mistake : signals.possibleMistakes()) {
            if (mistake.eventKey() != entry.eventKey()) {
                continue;
            }
            StoryMembers.Member member = grouped.stream()
                    .filter(candidate -> candidate.membershipKey() == mistake.membershipKey())
                    .findFirst().orElse(null);
            suggestions.add(new ManagementSuggestionDto(
                    "MAY_NOT_BELONG",
                    mistake.articleKey(),
                    mistake.membershipKey(),
                    member == null || member.headline() == null ? "" : member.headline(),
                    member == null || member.sourceName() == null ? "" : member.sourceName(),
                    member == null ? null : Rates.iso(member.publishedAt()),
                    mistake.reason(),
                    mistake.objectScore(),
                    mistake.cosine(),
                    entry.ref()));
        }
        return suggestions;
    }

    private List<ManagementChangeDto> history(ManagementIndex.Entry entry) {
        List<ManagementChangeDto> changes = new ArrayList<>();
        List<String> where = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (entry.storyKey() != null) {
            where.add("(',' || COALESCE(story_keys, '') || ',') LIKE ?");
            args.add("%," + entry.storyKey() + ",%");
        }
        if (entry.eventKey() != null) {
            where.add("(',' || COALESCE(event_keys, '') || ',') LIKE ?");
            args.add("%," + entry.eventKey() + ",%");
        }
        if (where.isEmpty()) {
            return changes;
        }
        jdbc.query("""
                SELECT action_key, administrator, action, occurred_at, previous_value, updated_value, reason,
                       article_keys, reversible, reversed_at, origin
                FROM cluster.fact_admin_action
                WHERE %s
                ORDER BY occurred_at DESC, action_key DESC
                FETCH FIRST 100 ROWS ONLY
                """.formatted(String.join(" OR ", where)), rs -> {
            String kind = ManagementChangeService.kindOf(rs.getString("action"));
            if (kind == null) {
                return;
            }
            boolean legacy = rs.getString("origin") == null;
            changes.add(new ManagementChangeDto(
                    rs.getLong("action_key"),
                    kind,
                    rs.getString("administrator"),
                    false,
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    rs.getString("previous_value"),
                    rs.getString("updated_value"),
                    rs.getString("reason"),
                    legacy ? null : firstKey(rs.getString("article_keys")),
                    entry.ref(),
                    !legacy && rs.getBoolean("reversible") && rs.getObject("reversed_at") == null,
                    rs.getObject("reversed_at") != null));
        }, args.toArray());
        if (entry.eventKey() != null) {
            jdbc.query("""
                    SELECT correction_key, kind, actor, occurred_at, prior_state, new_state, note, article_key
                    FROM cluster.fact_correction
                    WHERE subject_event_key = ? AND action_key IS NULL
                    ORDER BY occurred_at DESC, correction_key DESC
                    FETCH FIRST 100 ROWS ONLY
                    """, rs -> {
                changes.add(new ManagementChangeDto(
                        -rs.getLong("correction_key"),
                        rs.getString("kind"),
                        rs.getString("actor"),
                        false,
                        Rates.iso(Rates.instant(rs, "occurred_at")),
                        rs.getString("prior_state"),
                        rs.getString("new_state"),
                        rs.getString("note"),
                        Rates.nullableLong(rs, "article_key"),
                        entry.ref(),
                        false,
                        false));
            }, entry.eventKey());
        }
        changes.sort(Comparator.comparing(ManagementChangeDto::at, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ManagementChangeDto::id, Comparator.reverseOrder()));
        return changes.size() > 100 ? List.copyOf(changes.subList(0, 100)) : changes;
    }

    private static Long firstKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String first = raw.split(",")[0].trim();
        return !first.isEmpty() && first.length() < 19 && first.chars().allMatch(Character::isDigit)
                ? Long.parseLong(first) : null;
    }

    ManagementStoryActionsDto actions(ManagementIndex.Entry entry) {
        boolean writes = flags.isManagementWrites();
        boolean clustered = "CLUSTERED".equals(entry.origin()) && entry.eventKey() != null;
        boolean manual = "MANUAL".equals(entry.origin());
        List<String> blocked = new ArrayList<>();
        if (!writes) {
            blocked.add("READ_ONLY");
        }
        if (manual) {
            blocked.add("MANUAL_STORY");
        }
        if ("NOT_PUBLISHED".equals(entry.status())) {
            blocked.add("NOT_PUBLISHED");
        }
        if ("HIDDEN".equals(entry.status())) {
            blocked.add("ALREADY_HIDDEN");
        }
        if ("PUBLISHED".equals(entry.status())) {
            blocked.add("NOT_HIDDEN");
        }
        return new ManagementStoryActionsDto(
                !writes,
                writes && clustered,
                writes && clustered && entry.groupedCount() >= 1,
                writes && clustered && entry.groupedCount() >= 1,
                writes && clustered,
                writes && clustered && entry.groupedCount() >= 2,
                writes && (entry.storyKey() != null || clustered),
                writes && "HIDDEN".equals(entry.status()),
                writes && "PUBLISHED".equals(entry.status()),
                List.copyOf(blocked));
    }
}
