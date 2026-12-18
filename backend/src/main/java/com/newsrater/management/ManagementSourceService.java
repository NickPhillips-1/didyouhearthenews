package com.newsrater.management;

import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementApprovalChangeDto;
import com.newsrater.dto.ManagementCollectionRunDto;
import com.newsrater.dto.ManagementFeedDto;
import com.newsrater.dto.ManagementNewsSourceDetailDto;
import com.newsrater.dto.ManagementNewsSourceDto;
import com.newsrater.dto.ManagementRatingDto;
import com.newsrater.dto.ManagementSourceCountsDto;
import com.newsrater.dto.ManagementSourcePageDto;
import com.newsrater.dto.ManagementStoryArticleDto;
import com.newsrater.ingest.IngestSettings;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import com.newsrater.service.DomainUtil;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * News sources are publications ({@code ingest.dim_publisher}), not feeds. Axios with two feeds is one
 * row; its feeds are technical detail. Duplicates are flagged, never merged.
 */
@Service
public class ManagementSourceService {

    static final Set<String> TABS = Set.of("all", "approved", "waiting", "disabled", "unrated");
    static final Set<String> SORTS = Set.of("name", "articles", "published", "last_article", "health");
    private static final List<String> HEALTH_ORDER = List.of("FAILING", "DELAYED", "PAUSED", "NOT_COLLECTING", "WORKING");

    private final JdbcTemplate jdbc;
    private final ManagementIndex index;
    private final BiasDistributionService bias;
    private final FeatureFlags flags;
    private final ApplicationEventPublisher events;
    private final Duration pollDelay;
    private final Duration leaseFor;

    public ManagementSourceService(
            JdbcTemplate jdbc,
            ManagementIndex index,
            BiasDistributionService bias,
            FeatureFlags flags,
            ApplicationEventPublisher events,
            @Value("${news-rater.ingest.poll-delay:60000}") long pollDelayMs,
            IngestSettings ingest) {
        this.jdbc = jdbc;
        this.index = index;
        this.bias = bias;
        this.flags = flags;
        this.events = events;
        this.pollDelay = Duration.ofMillis(pollDelayMs <= 0 ? 60000 : pollDelayMs);
        this.leaseFor = ingest.getLeaseFor() == null ? Duration.ofMinutes(5) : ingest.getLeaseFor();
    }

    public ManagementSourcePageDto page(String tab, String q, String sort, String order, int page, int size) {
        String chosenTab = tab == null || tab.isBlank() ? "all" : tab;
        String chosenSort = sort == null || sort.isBlank() ? "name" : sort;
        if (!TABS.contains(chosenTab) || !SORTS.contains(chosenSort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown tab or sort.");
        }
        int pageSize = size <= 0 ? 50 : Math.min(size, 100);
        int pageNumber = Math.max(0, page);
        List<Publisher> publishers = publishers(Instant.now());
        ManagementSourceCountsDto counts = counts(publishers);
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        boolean ascending = order == null || order.isBlank()
                ? "name".equals(chosenSort) : "asc".equalsIgnoreCase(order);
        List<Publisher> matched = publishers.stream()
                .filter(publisher -> inTab(publisher, chosenTab))
                .filter(publisher -> needle.isEmpty() || publisher.matches(needle))
                .sorted(order(chosenSort, ascending))
                .toList();
        int from = Math.min(matched.size(), pageNumber * pageSize);
        int to = Math.min(matched.size(), from + pageSize);
        return new ManagementSourcePageDto(
                matched.subList(from, to).stream().map(Publisher::dto).toList(),
                pageNumber, pageSize, matched.size(), counts);
    }

    public ManagementNewsSourceDetailDto detail(String code) {
        Instant now = Instant.now();
        Publisher publisher = publishers(now).stream()
                .filter(candidate -> candidate.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found"));
        ManagementIndex.Snapshot snapshot = index.snapshot();
        List<ManagementFeedDto> feeds = new ArrayList<>();
        for (Feed feed : publisher.feeds) {
            feeds.add(new ManagementFeedDto(feed.code, feed.kind, feed.endpoint, feed.approved, feed.enabled,
                    Rates.iso(feed.reviewedAt), Rates.iso(feed.lastSuccess), Rates.iso(feed.lastFailure), feed.articles));
        }
        List<ManagementRatingDto> ratings = new ArrayList<>();
        for (String website : publisher.websites) {
            ManagementIndex.OutletRow outlet = snapshot.outletFor("https://" + website);
            Bias catalog = outlet == null ? null : outlet.bias();
            Bias proposal = proposal(snapshot, website);
            Bias counted = catalog != null && catalog.side() != null ? catalog : proposal;
            ratings.add(new ManagementRatingDto(
                    website,
                    outlet == null ? null : outlet.name(),
                    counted == null ? null : counted.name(),
                    counted == null ? null : catalog != null && catalog.side() != null ? "CATALOG" : "PROPOSAL",
                    proposal == null ? null : proposal.name()));
        }
        return new ManagementNewsSourceDetailDto(
                publisher.dto(), feeds, ratings, recentArticles(snapshot, code), recentRuns(code), approvalHistory(code));
    }

    /**
     * Approves every current feed of the publication so its articles can be collected and published.
     * Restarting the API does not take that approval back.
     */
    @Transactional
    public ManagementNewsSourceDetailDto approve(String code, String actor) {
        Instant now = Instant.now();
        String who = actor == null || actor.isBlank() ? "admin" : actor.length() > 64 ? actor.substring(0, 64) : actor;
        List<CurrentFeed> feeds = jdbc.query("""
                SELECT source_key, source_code, publisher_code, kind, endpoint, credential_env, approved, enabled
                FROM ingest.dim_source
                WHERE publisher_code = ? AND is_current = TRUE
                ORDER BY source_code
                """,
                (rs, row) -> new CurrentFeed(
                        rs.getLong("source_key"),
                        rs.getString("source_code"),
                        rs.getString("publisher_code"),
                        rs.getString("kind"),
                        rs.getString("endpoint"),
                        rs.getString("credential_env"),
                        rs.getBoolean("approved"),
                        rs.getBoolean("enabled")),
                code);
        if (feeds.isEmpty()) {
            Integer publishers = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE",
                    Integer.class, code);
            if (publishers == null || publishers == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found");
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This news source has no feeds to approve.");
        }
        boolean already = feeds.stream().allMatch(feed -> feed.approved && feed.enabled);
        if (!already) {
            for (CurrentFeed feed : feeds) {
                if (feed.approved && feed.enabled) {
                    ensureLease(feed.sourceCode, now);
                    continue;
                }
                jdbc.update("""
                        UPDATE ingest.dim_source
                        SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = ?,
                            record_version = record_version + 1
                        WHERE source_key = ?
                        """, Rates.ts(now), Rates.ts(now), who, feed.sourceKey);
                insertApprovedFeed(feed, who, now);
                ensureLease(feed.sourceCode, now);
            }
            index.changed();
            events.publishEvent(new ManagementChanged("SOURCE_APPROVAL_CHANGED", "SOURCES", null, null, code));
        }
        return detail(code);
    }

    private void insertApprovedFeed(CurrentFeed feed, String actor, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_source (
                        source_code, publisher_code, kind, endpoint, credential_env,
                        approved, reviewed_at, enabled, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                    VALUES (?, ?, ?, ?, ?, TRUE, ?, TRUE, TRUE, ?, ?, ?, ?, ?, NULL, 1)
                    """, new String[] {"source_key"});
            ps.setString(1, feed.sourceCode);
            ps.setString(2, feed.publisherCode);
            ps.setString(3, feed.kind);
            ps.setString(4, feed.endpoint);
            ps.setString(5, feed.credentialEnv);
            ps.setObject(6, Rates.ts(now).getValue());
            ps.setObject(7, Rates.ts(now).getValue());
            ps.setObject(8, Rates.ts(now).getValue());
            ps.setObject(9, Rates.ts(now).getValue());
            ps.setString(10, actor);
            ps.setString(11, actor);
            return ps;
        }, keys);
    }

    private void ensureLease(String sourceCode, Instant now) {
        jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                SELECT ?, NULL, NULL, 0, ?, ?, 'management', 'management', NULL, 1
                WHERE NOT EXISTS (
                    SELECT 1 FROM ingest.ops_source_lease WHERE source_code = ?
                )
                """, sourceCode, Rates.ts(now), Rates.ts(now), sourceCode);
    }

    private record CurrentFeed(
            long sourceKey,
            String sourceCode,
            String publisherCode,
            String kind,
            String endpoint,
            String credentialEnv,
            boolean approved,
            boolean enabled) {
    }

    /** Every current publisher with its feeds, websites, counts, rating, and collection health. */
    List<Publisher> publishers(Instant now) {
        ManagementIndex.Snapshot snapshot = index.snapshot();
        Map<String, Publisher> publishers = new LinkedHashMap<>();
        jdbc.query("""
                SELECT publisher_code, name, valid_from FROM ingest.dim_publisher
                WHERE is_current = TRUE
                ORDER BY name, publisher_code
                """, rs -> {
            String code = rs.getString("publisher_code");
            publishers.put(code, new Publisher(code, rs.getString("name"), Rates.instant(rs, "valid_from")));
        });
        Map<String, List<String>> websites = snapshot.directory().websites();
        for (Publisher publisher : publishers.values()) {
            publisher.websites.addAll(websites.getOrDefault(publisher.code, List.of()));
        }
        Instant dayAgo = now.minus(Duration.ofHours(24));
        Instant leaseStart = now.minus(leaseFor);
        jdbc.query("""
                SELECT s.source_code, s.publisher_code, s.kind, s.endpoint, s.approved, s.enabled, s.reviewed_at,
                       (SELECT r.status FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.finished_at IS NOT NULL
                         ORDER BY r.finished_at DESC FETCH FIRST 1 ROW ONLY) AS last_status,
                       (SELECT r.status FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.finished_at IS NOT NULL
                         ORDER BY r.finished_at DESC OFFSET 1 ROW FETCH NEXT 1 ROW ONLY) AS previous_status,
                       (SELECT MAX(r.finished_at) FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.status = 'SUCCEEDED') AS last_success,
                       (SELECT MAX(r.finished_at) FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.status = 'FAILED') AS last_failure,
                       (SELECT COUNT(*) FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.status = 'FAILED' AND r.finished_at >= ?) AS failures,
                       (SELECT COUNT(*) FROM ingest.fact_ingestion_run r
                         WHERE r.source_code = s.source_code AND r.status = 'OPEN' AND r.started_at >= ?) AS running,
                       (SELECT COUNT(*) FROM ingest.bridge_article_source b WHERE b.source_code = s.source_code) AS articles
                FROM ingest.dim_source s
                WHERE s.is_current = TRUE
                ORDER BY s.source_code
                """, rs -> {
            Publisher publisher = publishers.get(rs.getString("publisher_code"));
            if (publisher == null) {
                return;
            }
            publisher.feeds.add(new Feed(
                    rs.getString("source_code"),
                    rs.getString("kind"),
                    rs.getString("endpoint"),
                    rs.getBoolean("approved"),
                    rs.getBoolean("enabled"),
                    Rates.instant(rs, "reviewed_at"),
                    rs.getString("last_status"),
                    rs.getString("previous_status"),
                    Rates.instant(rs, "last_success"),
                    Rates.instant(rs, "last_failure"),
                    rs.getLong("failures"),
                    rs.getLong("running") > 0,
                    rs.getLong("articles")));
        }, Rates.ts(dayAgo), Rates.ts(leaseStart));
        jdbc.query("""
                SELECT publisher_code, COUNT(*) AS n, MAX(inserted_at) AS last_at, MIN(inserted_at) AS first_at,
                       SUM(CASE WHEN inserted_at >= ? THEN 1 ELSE 0 END) AS recent
                FROM ingest.dim_article
                GROUP BY publisher_code
                """, rs -> {
            Publisher publisher = publishers.get(rs.getString("publisher_code"));
            if (publisher != null) {
                publisher.collected = rs.getLong("n");
                publisher.lastArticle = Rates.instant(rs, "last_at");
                publisher.firstArticle = Rates.instant(rs, "first_at");
                publisher.recent = rs.getLong("recent");
            }
        }, Rates.ts(dayAgo));
        for (ManagementIndex.Entry entry : snapshot.entries()) {
            if (!entry.published()) {
                continue;
            }
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                Publisher publisher = publishers.get(article.identity());
                if (publisher != null) {
                    publisher.published++;
                }
            }
        }
        for (Publisher publisher : publishers.values()) {
            rate(snapshot, publisher);
            publisher.health = health(publisher, now);
        }
        duplicates(publishers);
        return new ArrayList<>(publishers.values());
    }

    private void rate(ManagementIndex.Snapshot snapshot, Publisher publisher) {
        for (String website : publisher.websites) {
            ManagementIndex.OutletRow outlet = snapshot.outletFor("https://" + website);
            if (outlet != null && outlet.bias() != null && outlet.bias().side() != null) {
                publisher.lean = outlet.bias();
                publisher.leanSource = "CATALOG";
                return;
            }
        }
        for (String website : publisher.websites) {
            Bias proposal = proposal(snapshot, website);
            if (proposal != null) {
                publisher.lean = proposal;
                publisher.leanSource = "PROPOSAL";
                return;
            }
        }
    }

    /** The proposal the public bar would use for an article on this website. */
    private Bias proposal(ManagementIndex.Snapshot snapshot, String website) {
        Article probe = new Article("https://" + website + "/", registrable(website));
        Bias counted = bias.countedBias(probe, snapshot.proposals());
        return counted == null || counted.side() == null ? null : counted;
    }

    private static String registrable(String website) {
        String domain = DomainUtil.registrableDomain("https://" + website);
        return domain == null ? website : domain;
    }

    private String health(Publisher publisher, Instant now) {
        if (!flags.isIngest()) {
            return "PAUSED";
        }
        List<Feed> collecting = publisher.feeds.stream().filter(feed -> feed.approved && feed.enabled).toList();
        if (collecting.isEmpty()) {
            return "NOT_COLLECTING";
        }
        for (Feed feed : collecting) {
            if ("FAILED".equals(feed.lastStatus) && "FAILED".equals(feed.previousStatus)) {
                return "FAILING";
            }
        }
        Instant stale = now.minus(pollDelay.multipliedBy(3));
        for (Feed feed : collecting) {
            boolean ranBefore = feed.lastStatus != null;
            if (ranBefore && (feed.lastSuccess == null || feed.lastSuccess.isBefore(stale))) {
                return "DELAYED";
            }
        }
        return "WORKING";
    }

    /** Different publishers that share a registrable website domain, or a name once case and a leading "the" are dropped. */
    private static void duplicates(Map<String, Publisher> publishers) {
        Map<String, Set<String>> byDomain = new HashMap<>();
        Map<String, Set<String>> byName = new HashMap<>();
        for (Publisher publisher : publishers.values()) {
            for (String website : publisher.websites) {
                byDomain.computeIfAbsent(registrable(website), ignored -> new LinkedHashSet<>()).add(publisher.code);
            }
            byName.computeIfAbsent(normalizedName(publisher.name), ignored -> new LinkedHashSet<>()).add(publisher.code);
        }
        for (Map<String, Set<String>> groups : List.of(byDomain, byName)) {
            for (Set<String> codes : groups.values()) {
                if (codes.size() < 2) {
                    continue;
                }
                for (String code : codes) {
                    for (String other : codes) {
                        if (!other.equals(code)) {
                            publishers.get(code).duplicates.add(other);
                        }
                    }
                }
            }
        }
    }

    static String normalizedName(String name) {
        String folded = name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return folded.startsWith("the ") ? folded.substring(4) : folded;
    }

    private static ManagementSourceCountsDto counts(List<Publisher> publishers) {
        long approved = publishers.stream().filter(publisher -> "APPROVED".equals(publisher.approval())).count();
        long disabled = publishers.stream().filter(publisher -> !publisher.anyEnabled()).count();
        long unrated = publishers.stream().filter(publisher -> publisher.lean == null).count();
        long duplicates = publishers.stream().filter(publisher -> !publisher.duplicates.isEmpty()).count();
        return new ManagementSourceCountsDto(publishers.size(), approved, publishers.size() - approved, disabled, unrated,
                duplicates);
    }

    private static boolean inTab(Publisher publisher, String tab) {
        return switch (tab) {
            case "approved" -> "APPROVED".equals(publisher.approval());
            case "waiting" -> "WAITING".equals(publisher.approval());
            case "disabled" -> !publisher.anyEnabled();
            case "unrated" -> publisher.lean == null;
            default -> true;
        };
    }

    private static Comparator<Publisher> order(String sort, boolean ascending) {
        Comparator<Publisher> primary = switch (sort) {
            case "articles" -> Comparator.comparingLong(publisher -> publisher.collected);
            case "published" -> Comparator.comparingLong(publisher -> publisher.published);
            case "last_article" -> Comparator.comparing(publisher -> publisher.lastArticle,
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            case "health" -> Comparator.comparingInt(publisher -> -HEALTH_ORDER.indexOf(publisher.health));
            default -> Comparator.comparing(publisher -> normalizedName(publisher.name));
        };
        if (!ascending) {
            primary = primary.reversed();
        }
        return primary.thenComparing(publisher -> publisher.code);
    }

    private List<ManagementStoryArticleDto> recentArticles(ManagementIndex.Snapshot snapshot, String code) {
        Map<String, ManagementIndex.Entry> storyByUrl = new HashMap<>();
        for (ManagementIndex.Entry entry : snapshot.entries()) {
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                storyByUrl.putIfAbsent(article.url(), entry);
            }
        }
        return jdbc.query("""
                SELECT a.article_key, a.canonical_url, a.inserted_at, COALESCE(fa.headline, f.headline) AS headline,
                       COALESCE(f.published_at, fa.published_at) AS published_at, m.membership_key, m.state, m.veto,
                       m.actor, m.duplicate_of, p.name AS publisher_name,
                       (SELECT x.action FROM cluster.fact_audit x
                         WHERE x.article_key = a.article_key AND x.actor = 'cluster'
                           AND x.action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE')
                         ORDER BY x.audit_key FETCH FIRST 1 ROW ONLY) AS decision,
                       (SELECT x.occurred_at FROM cluster.fact_audit x
                         WHERE x.article_key = a.article_key AND x.actor = 'cluster'
                           AND x.action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE')
                         ORDER BY x.audit_key FETCH FIRST 1 ROW ONLY) AS decided_at
                FROM ingest.dim_article a
                LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                LEFT JOIN cluster.fact_membership m ON m.article_key = a.article_key
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE a.publisher_code = ?
                ORDER BY a.inserted_at DESC, a.article_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> {
            String url = rs.getString("canonical_url");
            String headline = rs.getString("headline");
            ManagementIndex.Entry story = url == null ? null : storyByUrl.get(url);
            ManagementIndex.PublicArticle shown = null;
            if (story != null) {
                shown = story.articles().stream().filter(article -> url.equals(article.url())).findFirst().orElse(null);
            }
            Article article = shown != null ? shown.article() : snapshot.articleFor(url, headline);
            Bias lean = bias.countedBias(article, snapshot.proposals());
            String state = rs.getString("state");
            String articleState = state == null ? "NOT_PROCESSED" : switch (state) {
                case "APPROVED" -> "GROUPED";
                case "PENDING" -> "WAITING";
                default -> "REJECTED";
            };
            String reason = state == null ? "NOT_PROCESSED"
                    : "PENDING".equals(state) ? ManagementStoryService.held(rs.getString("veto"))
                    : "REJECTED".equals(state) ? "REJECTED_BY_ADMIN"
                    : "UNPUBLISHABLE".equals(state) ? "NOT_PROCESSED"
                    : rs.getObject("duplicate_of") != null ? "DUPLICATE_COPY"
                    : !"cluster".equals(rs.getString("actor")) ? "APPROVED_BY_ADMIN"
                    : "CREATE".equals(rs.getString("decision")) ? "STARTED_STORY" : "SAME_SUBJECT_AND_ACTION";
            String name = rs.getString("publisher_name");
            return new ManagementStoryArticleDto(
                    rs.getLong("article_key"),
                    Rates.nullableLong(rs, "membership_key"),
                    shown == null ? null : shown.publicArticleId(),
                    headline == null ? "" : headline,
                    url,
                    code,
                    name == null ? code : name,
                    article.getDomain(),
                    Rates.iso(Rates.instant(rs, "published_at")),
                    Rates.iso(Rates.instant(rs, "inserted_at")),
                    lean == null ? null : lean.name(),
                    ManagementStoryService.leanSource(article, lean),
                    articleState,
                    shown != null && story.published(),
                    rs.getObject("duplicate_of") != null,
                    rs.getString("decision"),
                    rs.getString("decision") != null,
                    Rates.iso(Rates.instant(rs, "decided_at")),
                    reason,
                    List.of());
        }, code);
    }

    private List<ManagementCollectionRunDto> recentRuns(String code) {
        return jdbc.query("""
                SELECT r.run_key, r.source_code, r.status, r.started_at, r.finished_at, r.updated_count,
                       r.unchanged_count, r.reject_count, r.failure_code,
                       (SELECT COUNT(*) FROM ingest.dim_article a WHERE a.run_key = r.run_key) AS new_articles
                FROM ingest.fact_ingestion_run r
                JOIN ingest.dim_source s ON s.source_code = r.source_code AND s.is_current = TRUE
                WHERE s.publisher_code = ?
                ORDER BY r.started_at DESC, r.run_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> run(rs), code);
    }

    static ManagementCollectionRunDto run(java.sql.ResultSet rs) throws java.sql.SQLException {
        Instant started = Rates.instant(rs, "started_at");
        Instant finished = Rates.instant(rs, "finished_at");
        String status = rs.getString("status");
        return new ManagementCollectionRunDto(
                rs.getLong("run_key"),
                rs.getString("source_code"),
                "OPEN".equals(status) ? "RUNNING" : status,
                Rates.iso(started),
                Rates.iso(finished),
                started == null || finished == null ? null : Math.max(0, Duration.between(started, finished).toMillis()),
                (Integer) rs.getObject("updated_count", Integer.class),
                (Integer) rs.getObject("unchanged_count", Integer.class),
                (Integer) rs.getObject("reject_count", Integer.class),
                rs.getLong("new_articles"),
                rs.getString("failure_code"));
    }

    private List<ManagementApprovalChangeDto> approvalHistory(String code) {
        return jdbc.query("""
                SELECT source_code, approved, enabled, valid_from, valid_to
                FROM ingest.dim_source
                WHERE publisher_code = ?
                ORDER BY source_code, valid_from
                """, (rs, row) -> new ManagementApprovalChangeDto(
                rs.getString("source_code"),
                rs.getBoolean("approved"),
                rs.getBoolean("enabled"),
                Rates.iso(Rates.instant(rs, "valid_from")),
                Rates.iso(Rates.instant(rs, "valid_to"))), code);
    }

    /** One publication with what the News sources page shows about it. */
    static final class Publisher {
        final String code;
        final String name;
        final Instant since;
        final List<String> websites = new ArrayList<>();
        final List<Feed> feeds = new ArrayList<>();
        final Set<String> duplicates = new LinkedHashSet<>();
        long collected;
        long published;
        long recent;
        Instant lastArticle;
        Instant firstArticle;
        Bias lean;
        String leanSource;
        String health;

        Publisher(String code, String name, Instant since) {
            this.code = code;
            this.name = name == null ? code : name;
            this.since = since;
        }

        String approval() {
            return feeds.stream().anyMatch(feed -> feed.approved) ? "APPROVED" : "WAITING";
        }

        boolean anyEnabled() {
            return feeds.stream().anyMatch(feed -> feed.enabled);
        }

        boolean collecting() {
            return feeds.stream().anyMatch(feed -> feed.approved && feed.enabled);
        }

        boolean matches(String needle) {
            return name.toLowerCase(Locale.ROOT).contains(needle)
                    || code.toLowerCase(Locale.ROOT).contains(needle)
                    || websites.stream().anyMatch(website -> website.contains(needle));
        }

        Instant lastSuccess() {
            return feeds.stream().map(feed -> feed.lastSuccess).filter(java.util.Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
        }

        long failures() {
            return feeds.stream().mapToLong(feed -> feed.failures).sum();
        }

        ManagementNewsSourceDto dto() {
            return new ManagementNewsSourceDto(
                    code,
                    name,
                    List.copyOf(websites),
                    lean == null ? null : lean.name(),
                    lean == null ? null : leanSource,
                    approval(),
                    anyEnabled(),
                    feeds.size(),
                    collected,
                    published,
                    Rates.iso(lastArticle),
                    health,
                    Rates.iso(lastSuccess()),
                    failures(),
                    List.copyOf(duplicates));
        }
    }

    record Feed(
            String code,
            String kind,
            String endpoint,
            boolean approved,
            boolean enabled,
            Instant reviewedAt,
            String lastStatus,
            String previousStatus,
            Instant lastSuccess,
            Instant lastFailure,
            long failures,
            boolean running,
            long articles) {
    }
}
