package com.newsrater.management;

import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.cluster.ClusterStore;
import com.newsrater.cluster.ReviewContext;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementChangeRequest;
import com.newsrater.dto.ManagementChangeResultDto;
import com.newsrater.dto.ManagementReviewAnswerRequest;
import com.newsrater.dto.ManagementReviewAnswerResultDto;
import com.newsrater.dto.ManagementReviewCountsDto;
import com.newsrater.dto.ManagementReviewHistoryItemDto;
import com.newsrater.dto.ManagementReviewHistoryPageDto;
import com.newsrater.dto.ManagementReviewItemDto;
import com.newsrater.dto.ManagementReviewPageDto;
import com.newsrater.dto.ManagementReviewSideDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Needs review: only items a person has to look at, highest impact first, then the time they were
 * flagged. One id is one issue. An answer that changes the website needs writes; an answer that only
 * records a verdict does not. A second answer inserts a new correction row and leaves the earlier one.
 */
@Service
public class ManagementReviewService {

    static final List<String> CATEGORIES = List.of(
            "MAY_BELONG_TOGETHER", "MAY_BE_WRONG", "POSSIBLE_DUPLICATES", "WAITING_FOR_APPROVAL", "NEEDS_RATING");
    private static final List<String> PAIR_ANSWERS = List.of("BELONG_TOGETHER", "DIFFERENT", "NOT_SURE");

    private final JdbcTemplate jdbc;
    private final ManagementIndex index;
    private final GroupingSignals signals;
    private final ManagementSourceService sources;
    private final ManagementChangeService changes;
    private final ClusterReviewService reviews;
    private final ClusterStore clusters;
    private final BiasDistributionService bias;
    private final FeatureFlags flags;

    public ManagementReviewService(
            JdbcTemplate jdbc,
            ManagementIndex index,
            GroupingSignals signals,
            ManagementSourceService sources,
            ManagementChangeService changes,
            ClusterReviewService reviews,
            ClusterStore clusters,
            BiasDistributionService bias,
            FeatureFlags flags) {
        this.jdbc = jdbc;
        this.index = index;
        this.signals = signals;
        this.sources = sources;
        this.changes = changes;
        this.reviews = reviews;
        this.clusters = clusters;
        this.bias = bias;
        this.flags = flags;
    }

    public ManagementReviewPageDto page(
            String category, String priority, String status, String q, String from, String to, String cursor, int size) {
        String categoryFilter = blank(category);
        String priorityFilter = blank(priority);
        String statusFilter = blank(status);
        String query = blank(q);
        if (categoryFilter != null && !CATEGORIES.contains(categoryFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown category.");
        }
        if (priorityFilter != null && !List.of(ReviewPriority.HIGH, ReviewPriority.MEDIUM, ReviewPriority.LOW).contains(priorityFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown priority.");
        }
        if (statusFilter != null && !List.of("new", "answered").contains(statusFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status.");
        }
        Instant fromAt = startOf(from, "from");
        Instant toStart = startOf(to, "to");
        Instant toAt = toStart == null ? null : toStart.plus(java.time.Duration.ofDays(1));
        int pageSize = size <= 0 ? 20 : Math.min(size, 50);
        List<ManagementReviewItemDto> all = items(Instant.now());
        ManagementReviewCountsDto counts = counts(all, todayStats());
        String needle = query == null ? null : query.toLowerCase(Locale.ROOT);
        List<ManagementReviewItemDto> scoped = all.stream()
                .filter(item -> matches(item, categoryFilter, priorityFilter, statusFilter, needle, fromAt, toAt))
                .toList();
        String after = decode(cursor);
        int start = 0;
        if (after != null) {
            start = scoped.size();
            for (int i = 0; i < scoped.size(); i++) {
                if (sortKey(scoped.get(i)).compareTo(after) > 0) {
                    start = i;
                    break;
                }
            }
        }
        int end = Math.min(scoped.size(), start + pageSize);
        List<ManagementReviewItemDto> page = scoped.subList(start, end);
        String next = end < scoped.size() && !page.isEmpty() ? encode(sortKey(page.get(page.size() - 1))) : null;
        return new ManagementReviewPageDto(List.copyOf(page), counts, next);
    }

    public ManagementReviewCountsDto counts() {
        return counts(items(Instant.now()), todayStats());
    }

    public ManagementReviewAnswerResultDto answer(String itemId, ManagementReviewAnswerRequest request, String actor) {
        String answer = request == null || request.answer() == null ? null : request.answer().trim();
        if (answer == null || !List.of("BELONG_TOGETHER", "DIFFERENT", "APPROVE", "REJECT", "NOT_SURE").contains(answer)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown answer.");
        }
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();
        ManagementReviewItemDto item = items(Instant.now()).stream()
                .filter(candidate -> candidate.id().equals(itemId))
                .findFirst()
                .orElse(null);
        if (item == null) {
            if (itemId == null || !itemId.matches("(held|borderline)-\\d{1,18}|similar-\\d{1,18}-\\d{1,18}|(approval|rating)-.+")) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
            }
            return result(itemId, answer, "ALREADY_RESOLVED", null);
        }
        if (item.answers().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This item is answered on its news source.");
        }
        ReviewContext verdict = new ReviewContext(null, "NEEDS_REVIEW", itemId, answer, note);
        String reason = note == null ? "Needs review: " + answer : note;
        switch (item.category()) {
            case "MAY_BELONG_TOGETHER" -> {
                if ("NOT_SURE".equals(answer)) {
                    reviews.verdict("NOT_SURE", item.left().articleId(), eventOf(item.right()), null, actor, verdict);
                    return recorded(itemId, answer);
                }
                boolean together = "BELONG_TOGETHER".equals(answer) || "APPROVE".equals(answer);
                if (!flags.isManagementWrites()) {
                    return result(itemId, answer, "BLOCKED_READ_ONLY", null);
                }
                ClusterStore.Membership member = clusters.membership(item.membershipId()).orElse(null);
                if (together && member != null && !clusters.granted(member.publisherCode())) {
                    reviews.approve(member.membershipKey(), actor, verdict);
                    index.changed();
                    return recorded(itemId, answer);
                }
                return change(itemId, answer, actor, new ManagementChangeRequest(
                        together ? "APPROVE_ARTICLE" : "REJECT_ARTICLE", item.right().storyRef(),
                        item.left().articleId(), null, List.of(), null, reason, "NEEDS_REVIEW"));
            }
            case "MAY_BE_WRONG" -> {
                if ("NOT_SURE".equals(answer)) {
                    reviews.verdict("NOT_SURE", item.left().articleId(), eventOf(item.right()), null, actor, verdict);
                    return recorded(itemId, answer);
                }
                if ("BELONG_TOGETHER".equals(answer) || "APPROVE".equals(answer)) {
                    reviews.verdict("CONFIRM_ARTICLE", item.left().articleId(), eventOf(item.right()), null, actor,
                            verdict);
                    index.changed();
                    return recorded(itemId, answer);
                }
                if (!flags.isManagementWrites()) {
                    return result(itemId, answer, "BLOCKED_READ_ONLY", null);
                }
                return change(itemId, answer, actor, new ManagementChangeRequest(
                        "REMOVE_ARTICLE", item.right().storyRef(), item.left().articleId(), null, List.of(), null,
                        reason, "NEEDS_REVIEW"));
            }
            case "POSSIBLE_DUPLICATES" -> {
                Long first = eventOf(item.left());
                Long second = eventOf(item.right());
                if ("NOT_SURE".equals(answer)) {
                    reviews.verdict("NOT_SURE", null, first, second, actor, verdict);
                    return recorded(itemId, answer);
                }
                if ("DIFFERENT".equals(answer) || "REJECT".equals(answer)) {
                    reviews.verdict("MARK_DIFFERENT", null, first, second, actor, verdict);
                    return recorded(itemId, answer);
                }
                if (!flags.isManagementWrites()) {
                    return result(itemId, answer, "BLOCKED_READ_ONLY", null);
                }
                return change(itemId, answer, actor, new ManagementChangeRequest(
                        "COMBINE_STORIES", item.left().storyRef(), null, item.right().storyRef(), List.of(), null,
                        reason, "NEEDS_REVIEW"));
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This item is answered on its news source.");
        }
    }

    private ManagementReviewAnswerResultDto change(
            String itemId, String answer, String actor, ManagementChangeRequest request) {
        try {
            ManagementChangeResultDto applied = changes.apply(request, actor, itemId, answer);
            return result(itemId, answer, "APPLIED", applied.changeId());
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return result(itemId, answer, "ALREADY_RESOLVED", null);
            }
            throw ex;
        }
    }

    private ManagementReviewAnswerResultDto recorded(String itemId, String answer) {
        return result(itemId, answer, "RECORDED", null);
    }

    private ManagementReviewAnswerResultDto result(String itemId, String answer, String outcome, Long changeId) {
        return new ManagementReviewAnswerResultDto(itemId, answer, outcome, changeId, counts());
    }

    private Long eventOf(ManagementReviewSideDto side) {
        if (side == null || side.storyRef() == null) {
            return null;
        }
        ManagementIndex.Entry entry = index.snapshot().byRef(side.storyRef());
        return entry == null ? null : entry.eventKey();
    }

    List<ManagementReviewItemDto> items(Instant now) {
        ManagementIndex.Snapshot snapshot = index.snapshot();
        Map<String, String> previous = previousAnswers();
        List<ManagementReviewItemDto> items = new ArrayList<>();
        items.addAll(held(snapshot, previous));
        items.addAll(borderline(snapshot, previous));
        items.addAll(duplicates(snapshot, previous, now));
        items.addAll(sourceItems(snapshot, now));
        List<ManagementReviewItemDto> unique = dedupe(items);
        unique.sort(Comparator.comparing(ManagementReviewService::sortKey));
        return unique;
    }

    private List<ManagementReviewItemDto> held(ManagementIndex.Snapshot snapshot, Map<String, String> previous) {
        Map<Long, Set<String>> coreObjects = coreObjects();
        return jdbc.query("""
                SELECT m.membership_key, m.article_key, m.event_key, m.veto, m.object_score, m.cosine, m.shared_entities,
                       a.canonical_url, a.publisher_code, COALESCE(p.name, a.publisher_code) AS source_name,
                       COALESCE(fa.headline, f.headline) AS headline,
                       COALESCE(f.published_at, fa.published_at) AS published_at, f.object_tokens,
                       COALESCE((SELECT MAX(x.occurred_at) FROM cluster.fact_audit x
                                  WHERE x.article_key = m.article_key AND x.action = 'REVIEW'), a.inserted_at) AS flagged_at
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                LEFT JOIN ingest.fact_article fa ON fa.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key AND f.embedder_version = 'hashing-v1'
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.state = 'PENDING' AND m.event_key IS NOT NULL
                """, (rs, row) -> {
            long eventKey = rs.getLong("event_key");
            ManagementIndex.Entry story = snapshot.byEvent(eventKey);
            String id = "held-" + rs.getLong("membership_key");
            Set<String> terms = new LinkedHashSet<>(entities(rs.getString("shared_entities")));
            Set<String> core = coreObjects.getOrDefault(eventKey, Set.of());
            for (String token : StoryMembers.words(rs.getString("object_tokens"))) {
                if (core.contains(token)) {
                    terms.add(token);
                }
            }
            String url = rs.getString("canonical_url");
            String headline = rs.getString("headline");
            return new ManagementReviewItemDto(
                    id,
                    "MAY_BELONG_TOGETHER",
                    ManagementStoryService.reviewReason(rs.getString("veto")),
                    Rates.iso(Rates.instant(rs, "flagged_at")),
                    articleSide(snapshot, rs.getLong("article_key"), url, headline, rs.getString("source_name"),
                            Rates.instant(rs, "published_at")),
                    storySide(story, eventKey),
                    List.copyOf(terms),
                    Rates.nullableDouble(rs, "object_score"),
                    Rates.nullableDouble(rs, "cosine"),
                    rs.getLong("membership_key"),
                    rs.getString("publisher_code"),
                    previous.get(id),
                    PAIR_ANSWERS,
                    ReviewPriority.of("MAY_BELONG_TOGETHER", null, story == null ? Refs.event(eventKey) : story.ref()));
        });
    }

    private List<ManagementReviewItemDto> borderline(ManagementIndex.Snapshot snapshot, Map<String, String> previous) {
        List<GroupingSignals.Mistake> mistakes = signals.possibleMistakes();
        if (mistakes.isEmpty()) {
            return List.of();
        }
        Map<Long, Object[]> details = new HashMap<>();
        for (List<Long> chunk : StoryMembers.chunks(mistakes.stream().map(GroupingSignals.Mistake::articleKey).toList())) {
            jdbc.query("""
                    SELECT a.article_key, a.canonical_url, a.publisher_code, COALESCE(p.name, a.publisher_code) AS source_name,
                           COALESCE(fa.headline, f.headline) AS headline,
                           COALESCE(f.published_at, fa.published_at) AS published_at
                    FROM ingest.dim_article a
                    LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                    LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                    LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                    WHERE a.article_key IN (%s)
                    """.formatted(StoryMembers.marks(chunk.size())), rs -> {
                details.put(rs.getLong("article_key"), new Object[] {
                        rs.getString("canonical_url"), rs.getString("headline"), rs.getString("source_name"),
                        Rates.instant(rs, "published_at"), rs.getString("publisher_code")});
            }, chunk.toArray());
        }
        List<ManagementReviewItemDto> items = new ArrayList<>();
        for (GroupingSignals.Mistake mistake : mistakes) {
            Object[] detail = details.get(mistake.articleKey());
            if (detail == null) {
                continue;
            }
            String id = "borderline-" + mistake.membershipKey();
            items.add(new ManagementReviewItemDto(
                    id,
                    "MAY_BE_WRONG",
                    mistake.reason(),
                    Rates.iso(mistake.flaggedAt()),
                    articleSide(snapshot, mistake.articleKey(), (String) detail[0], (String) detail[1], (String) detail[2],
                            (Instant) detail[3]),
                    storySide(snapshot.byEvent(mistake.eventKey()), mistake.eventKey()),
                    entities(mistake.sharedEntities()),
                    mistake.objectScore(),
                    mistake.cosine(),
                    mistake.membershipKey(),
                    (String) detail[4],
                    previous.get(id),
                    PAIR_ANSWERS,
                    ReviewPriority.of("MAY_BE_WRONG", null,
                            storySide(snapshot.byEvent(mistake.eventKey()), mistake.eventKey()).storyRef())));
        }
        return items;
    }

    private List<ManagementReviewItemDto> duplicates(
            ManagementIndex.Snapshot snapshot, Map<String, String> previous, Instant now) {
        List<ManagementReviewItemDto> items = new ArrayList<>();
        for (GroupingSignals.Duplicate pair : signals.possibleDuplicates(now)) {
            ManagementIndex.Entry first = snapshot.byEvent(pair.firstEvent());
            ManagementIndex.Entry second = snapshot.byEvent(pair.secondEvent());
            if (first == null || second == null) {
                continue;
            }
            String id = "similar-" + pair.firstEvent() + "-" + pair.secondEvent();
            items.add(new ManagementReviewItemDto(
                    id,
                    "POSSIBLE_DUPLICATES",
                    "SIMILAR_HEADLINES",
                    Rates.iso(pair.flaggedAt()),
                    storySide(first, pair.firstEvent()),
                    storySide(second, pair.secondEvent()),
                    List.of(),
                    null,
                    null,
                    null,
                    null,
                    previous.get(id),
                    PAIR_ANSWERS,
                    ReviewPriority.of("POSSIBLE_DUPLICATES", first.ref(), second.ref())));
        }
        return items;
    }

    private List<ManagementReviewItemDto> sourceItems(ManagementIndex.Snapshot snapshot, Instant now) {
        Map<String, long[]> waiting = new HashMap<>();
        Map<String, Instant> since = new HashMap<>();
        jdbc.query("""
                SELECT a.publisher_code, COUNT(*) AS n, MIN(a.inserted_at) AS first_at
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.state = 'APPROVED' AND m.duplicate_of IS NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM ingest.dim_source s
                      WHERE s.publisher_code = a.publisher_code AND s.is_current = TRUE
                        AND s.approved = TRUE AND s.enabled = TRUE)
                GROUP BY a.publisher_code
                """, rs -> {
            waiting.put(rs.getString("publisher_code"), new long[] {rs.getLong("n")});
            since.put(rs.getString("publisher_code"), Rates.instant(rs, "first_at"));
        });
        List<ManagementReviewItemDto> items = new ArrayList<>();
        Set<String> registered = new HashSet<>();
        jdbc.query("""
                SELECT previous_value FROM cluster.fact_admin_action
                WHERE action = 'SOURCE_REGISTERED' AND previous_value IS NOT NULL
                """, rs -> {
            registered.add(rs.getString("previous_value"));
        });
        for (ManagementSourceService.Publisher publisher : sources.publishers(now)) {
            boolean awaiting = "WAITING".equals(publisher.approval())
                    && (waiting.containsKey(publisher.code) || registered.contains(publisher.code));
            if (awaiting) {
                items.add(sourceItem("approval-" + publisher.code, "WAITING_FOR_APPROVAL", "NO_APPROVAL",
                        since.getOrDefault(publisher.code, publisher.since), publisher,
                        waiting.containsKey(publisher.code) ? (int) waiting.get(publisher.code)[0] : (int) publisher.collected));
            }
            if (publisher.collecting() && publisher.lean == null) {
                items.add(sourceItem("rating-" + publisher.code, "NEEDS_RATING", "NO_RATING",
                        publisher.firstArticle != null ? publisher.firstArticle : publisher.since, publisher,
                        (int) publisher.collected));
            }
        }
        return items;
    }

    private static ManagementReviewItemDto sourceItem(
            String id, String category, String reason, Instant flagged, ManagementSourceService.Publisher publisher,
            int articles) {
        return new ManagementReviewItemDto(
                id,
                category,
                reason,
                Rates.iso(flagged),
                new ManagementReviewSideDto("SOURCE", null, null, publisher.name, publisher.name, null,
                        publisher.lean == null ? null : publisher.lean.name(),
                        publisher.websites.isEmpty() ? null : "https://" + publisher.websites.get(0), articles),
                null,
                List.of(),
                null,
                null,
                null,
                publisher.code,
                null,
                List.of(),
                ReviewPriority.of(category, null, null));
    }

    private ManagementReviewSideDto articleSide(
            ManagementIndex.Snapshot snapshot, long articleKey, String url, String headline, String sourceName,
            Instant publishedAt) {
        Article article = snapshot.articleFor(url, headline);
        Bias lean = bias.countedBias(article, snapshot.proposals());
        return new ManagementReviewSideDto(
                "ARTICLE", articleKey, null, headline == null ? "" : headline, sourceName, Rates.iso(publishedAt),
                lean == null ? null : lean.name(), url, null);
    }

    private static ManagementReviewSideDto storySide(ManagementIndex.Entry story, long eventKey) {
        if (story == null) {
            return new ManagementReviewSideDto("STORY", null, Refs.event(eventKey), "", null, null, null, null, 0);
        }
        return new ManagementReviewSideDto(
                "STORY", null, story.ref(), story.headline() == null ? "" : story.headline(), null,
                Rates.iso(story.createdAt()), null, null, story.articleCount());
    }

    private Map<Long, Set<String>> coreObjects() {
        Map<Long, Set<String>> cores = new HashMap<>();
        jdbc.query("""
                SELECT e.event_key, f.object_tokens
                FROM cluster.dim_event e
                JOIN cluster.fact_feature f ON f.article_key = e.core_article_key AND f.embedder_version = 'hashing-v1'
                WHERE EXISTS (SELECT 1 FROM cluster.fact_membership m WHERE m.event_key = e.event_key AND m.state = 'PENDING')
                """, rs -> {
            cores.put(rs.getLong("event_key"), StoryMembers.words(rs.getString("object_tokens")));
        });
        return cores;
    }

    private Map<String, String> previousAnswers() {
        Map<String, String> answers = new HashMap<>();
        jdbc.query("""
                SELECT review_item, answer FROM cluster.fact_correction
                WHERE review_item IS NOT NULL AND answer IS NOT NULL AND reversed_at IS NULL
                ORDER BY occurred_at, correction_key
                """, rs -> {
            answers.put(rs.getString("review_item"), rs.getString("answer"));
        });
        return answers;
    }

    private static List<String> entities(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) {
                values.add(part.trim());
            }
        }
        return values;
    }

    static ManagementReviewCountsDto counts(List<ManagementReviewItemDto> items, long[] today) {
        long[] counts = new long[CATEGORIES.size()];
        long high = 0;
        for (ManagementReviewItemDto item : items) {
            int index = CATEGORIES.indexOf(item.category());
            if (index >= 0) {
                counts[index]++;
            }
            if (ReviewPriority.HIGH.equals(item.priority())) {
                high++;
            }
        }
        long reviewed = today == null ? 0 : today[0];
        long corrections = today == null ? 0 : today[1];
        return new ManagementReviewCountsDto(
                items.size(), counts[0], counts[1], counts[2], counts[3], counts[4], high, reviewed, corrections);
    }

    /** One row per id. The first copy wins, so a membership is not listed twice. */
    static List<ManagementReviewItemDto> dedupe(List<ManagementReviewItemDto> items) {
        Map<String, ManagementReviewItemDto> byId = new java.util.LinkedHashMap<>();
        for (ManagementReviewItemDto item : items) {
            byId.putIfAbsent(item.id(), item);
        }
        return new ArrayList<>(byId.values());
    }

    /** Priority first, then flagged time (missing times last), then category, then id. */
    static String sortKey(ManagementReviewItemDto item) {
        String at = "~";
        if (item.flaggedAt() != null) {
            Instant flagged = Instant.parse(item.flaggedAt());
            at = String.format("%015d%09d", flagged.getEpochSecond(), flagged.getNano());
        }
        return ReviewPriority.rank(item.priority()) + "|" + at + "|" + CATEGORIES.indexOf(item.category()) + "|" + item.id();
    }

    /**
     * Completed reviews, newest first. A later decision is another row. {@code scope=today} uses the
     * server's local midnight. {@code corrections} keeps grouping corrections only.
     */
    public ManagementReviewHistoryPageDto history(
            String category, String q, String from, String to, String scope, boolean correctionsOnly,
            String cursor, int size) {
        String categoryFilter = blank(category);
        if (categoryFilter != null && !CATEGORIES.contains(categoryFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown category.");
        }
        String scopeFilter = blank(scope);
        if (scopeFilter != null && !"today".equals(scopeFilter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown scope.");
        }
        ZoneId zone = ZoneId.systemDefault();
        Instant fromAt;
        Instant toAt;
        if ("today".equals(scopeFilter)) {
            LocalDate day = LocalDate.now(zone);
            fromAt = day.atStartOfDay(zone).toInstant();
            toAt = day.plusDays(1).atStartOfDay(zone).toInstant();
        } else {
            fromAt = startOf(from, "from");
            toAt = startOf(to, "to");
            if (toAt != null) {
                toAt = toAt.plus(java.time.Duration.ofDays(1));
            }
        }
        int pageSize = size <= 0 ? 50 : Math.min(size, 100);
        StringBuilder sql = new StringBuilder("""
                SELECT c.correction_key, c.kind, c.grouping_correction, c.answer, c.review_item,
                       c.story_key, c.subject_event_key, c.original_decision, c.original_version,
                       c.note, c.occurred_at, c.reversed_at,
                       COALESCE(
                         (SELECT fa.headline FROM ingest.fact_article fa WHERE fa.article_key = c.article_key
                            FETCH FIRST 1 ROW ONLY),
                         (SELECT f.headline FROM cluster.fact_feature f
                            WHERE f.article_key = c.article_key AND f.embedder_version = 'hashing-v1'
                            FETCH FIRST 1 ROW ONLY),
                         (SELECT ds.title FROM PUBLIC.dim_story ds WHERE ds.story_key = c.story_key),
                         ''
                       ) AS headline
                FROM cluster.fact_correction c
                WHERE (c.review_verdict = TRUE OR c.review_item IS NOT NULL OR c.origin = 'NEEDS_REVIEW')
                """);
        List<Object> args = new ArrayList<>();
        if (fromAt != null) {
            sql.append(" AND c.occurred_at >= ?");
            args.add(Rates.ts(fromAt));
        }
        if (toAt != null) {
            sql.append(" AND c.occurred_at < ?");
            args.add(Rates.ts(toAt));
        }
        if (correctionsOnly) {
            sql.append(" AND c.grouping_correction = TRUE");
        }
        String needle = blank(q);
        if (needle != null) {
            String like = "%" + needle.toLowerCase(Locale.ROOT) + "%";
            sql.append("""
                     AND (
                       LOWER(COALESCE(c.review_item, '')) LIKE ?
                       OR LOWER(COALESCE(c.answer, '')) LIKE ?
                       OR LOWER(COALESCE((SELECT fa.headline FROM ingest.fact_article fa
                            WHERE fa.article_key = c.article_key FETCH FIRST 1 ROW ONLY), '')) LIKE ?
                       OR LOWER(COALESCE((SELECT ds.title FROM PUBLIC.dim_story ds
                            WHERE ds.story_key = c.story_key), '')) LIKE ?
                     )
                    """);
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (categoryFilter != null) {
            sql.append(" AND (").append(CATEGORY_SQL).append(") = ?");
            args.add(categoryFilter);
        }
        long[] position = historyCursor(cursor);
        if (position != null) {
            sql.append(" AND (c.occurred_at < ? OR (c.occurred_at = ? AND c.correction_key < ?))");
            Instant at = Instant.ofEpochMilli(position[0]);
            args.add(Rates.ts(at));
            args.add(Rates.ts(at));
            args.add(position[1]);
        }
        sql.append(" ORDER BY c.occurred_at DESC, c.correction_key DESC FETCH FIRST ");
        sql.append(pageSize + 1).append(" ROWS ONLY");
        List<ManagementReviewHistoryItemDto> rows = jdbc.query(sql.toString(), (rs, row) -> historyRow(rs), args.toArray());
        String next = null;
        if (rows.size() > pageSize) {
            ManagementReviewHistoryItemDto last = rows.get(pageSize - 1);
            rows = new ArrayList<>(rows.subList(0, pageSize));
            next = encode(Instant.parse(last.occurredAt()).toEpochMilli() + "|" + last.id());
        }
        return new ManagementReviewHistoryPageDto(List.copyOf(rows), next);
    }

    private long[] todayStats() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = LocalDate.now(zone);
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        Long reviewed = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE review_verdict = TRUE AND reversed_at IS NULL AND occurred_at >= ? AND occurred_at < ?
                """, Long.class, Rates.ts(start), Rates.ts(end));
        Long corrections = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE grouping_correction = TRUE AND reversed_at IS NULL AND occurred_at >= ? AND occurred_at < ?
                """, Long.class, Rates.ts(start), Rates.ts(end));
        return new long[] {reviewed == null ? 0 : reviewed, corrections == null ? 0 : corrections};
    }

    private static boolean matches(
            ManagementReviewItemDto item, String category, String priority, String status, String q,
            Instant from, Instant to) {
        if (category != null && !category.equals(item.category())) {
            return false;
        }
        if (priority != null && !priority.equals(item.priority())) {
            return false;
        }
        if ("new".equals(status) && item.previousAnswer() != null) {
            return false;
        }
        if ("answered".equals(status) && item.previousAnswer() == null) {
            return false;
        }
        if (from != null || to != null) {
            if (item.flaggedAt() == null) {
                return false;
            }
            Instant flagged = Instant.parse(item.flaggedAt());
            if (from != null && flagged.isBefore(from)) {
                return false;
            }
            if (to != null && !flagged.isBefore(to)) {
                return false;
            }
        }
        if (q != null) {
            String hay = (text(item.left().headline()) + " "
                    + (item.right() == null ? "" : text(item.right().headline())) + " "
                    + text(item.left().sourceName())).toLowerCase(Locale.ROOT);
            if (!hay.contains(q)) {
                return false;
            }
        }
        return true;
    }

    private static ManagementReviewHistoryItemDto historyRow(ResultSet rs) throws SQLException {
        Long storyKey = Rates.nullableLong(rs, "story_key");
        Long eventKey = Rates.nullableLong(rs, "subject_event_key");
        String ref = storyKey != null ? Refs.story(storyKey) : eventKey != null ? Refs.event(eventKey) : null;
        String headline = rs.getString("headline");
        Instant occurred = Rates.instant(rs, "occurred_at");
        return new ManagementReviewHistoryItemDto(
                rs.getLong("correction_key"),
                categoryOf(rs.getString("review_item"), rs.getString("kind")),
                rs.getString("review_item"),
                headline == null ? "" : headline,
                ref,
                rs.getString("original_decision"),
                rs.getString("answer"),
                rs.getBoolean("grouping_correction"),
                Rates.iso(occurred),
                rs.getString("original_version"),
                rs.getString("note"),
                Rates.iso(Rates.instant(rs, "reversed_at")));
    }

    static String categoryOf(String reviewItem, String kind) {
        if (reviewItem != null) {
            if (reviewItem.startsWith("held-")) {
                return "MAY_BELONG_TOGETHER";
            }
            if (reviewItem.startsWith("borderline-")) {
                return "MAY_BE_WRONG";
            }
            if (reviewItem.startsWith("similar-")) {
                return "POSSIBLE_DUPLICATES";
            }
            if (reviewItem.startsWith("approval-")) {
                return "WAITING_FOR_APPROVAL";
            }
            if (reviewItem.startsWith("rating-")) {
                return "NEEDS_RATING";
            }
        }
        return switch (kind == null ? "" : kind) {
            case "APPROVE_ARTICLE", "REJECT_ARTICLE" -> "MAY_BELONG_TOGETHER";
            case "REMOVE_ARTICLE", "CONFIRM_ARTICLE", "MOVE_ARTICLE" -> "MAY_BE_WRONG";
            case "COMBINE_STORIES", "MARK_DIFFERENT", "SEPARATE_ARTICLES" -> "POSSIBLE_DUPLICATES";
            default -> null;
        };
    }

    private static final String CATEGORY_SQL = """
            CASE
              WHEN c.review_item LIKE 'held-%' THEN 'MAY_BELONG_TOGETHER'
              WHEN c.review_item LIKE 'borderline-%' THEN 'MAY_BE_WRONG'
              WHEN c.review_item LIKE 'similar-%' THEN 'POSSIBLE_DUPLICATES'
              WHEN c.review_item LIKE 'approval-%' THEN 'WAITING_FOR_APPROVAL'
              WHEN c.review_item LIKE 'rating-%' THEN 'NEEDS_RATING'
              WHEN c.kind IN ('APPROVE_ARTICLE', 'REJECT_ARTICLE') THEN 'MAY_BELONG_TOGETHER'
              WHEN c.kind IN ('REMOVE_ARTICLE', 'CONFIRM_ARTICLE', 'MOVE_ARTICLE') THEN 'MAY_BE_WRONG'
              WHEN c.kind IN ('COMBINE_STORIES', 'MARK_DIFFERENT', 'SEPARATE_ARTICLES') THEN 'POSSIBLE_DUPLICATES'
              ELSE ''
            END
            """;

    private static String blank(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static Instant startOf(String raw, String name) {
        String value = blank(raw);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant();
        } catch (java.time.format.DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + " must be a date.");
        }
    }

    private static long[] historyCursor(String cursor) {
        String raw = decode(cursor);
        if (raw == null) {
            return null;
        }
        int split = raw.indexOf('|');
        if (split < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown cursor.");
        }
        try {
            return new long[] {Long.parseLong(raw.substring(0, split)), Long.parseLong(raw.substring(split + 1))};
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown cursor.");
        }
    }

    private static String encode(String key) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown cursor.");
        }
    }
}
