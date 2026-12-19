package com.newsrater.management;

import com.newsrater.dto.ManagementNewsSourceDetailDto;
import com.newsrater.dto.ManagementSourceArticlePreviewDto;
import com.newsrater.dto.ManagementSourceDraftRequest;
import com.newsrater.dto.ManagementSourcePreviewDto;
import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import com.newsrater.ingest.fetch.IngestFetchException;
import com.newsrater.ingest.fetch.RssFeedParser;
import com.newsrater.model.Bias;
import com.newsrater.service.DomainUtil;
import java.net.URI;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Adds and adjusts news sources without approving them. Fetching uses the ingest client, which
 * refuses private addresses and re-checks every redirect. A test does not open a collection run.
 */
@Service
public class SourceOnboardingService {

    static final Set<Integer> INTERVALS = Set.of(300, 900, 3600, 21600, 86400);
    private static final int PREVIEW_LIMIT = 8;

    private final JdbcTemplate jdbc;
    private final ManagementSourceService sources;
    private final ManagementIndex index;
    private final HttpsFetchClient http;
    private final RssFeedParser rss;
    private final ApplicationEventPublisher events;

    public SourceOnboardingService(
            JdbcTemplate jdbc,
            ManagementSourceService sources,
            ManagementIndex index,
            HttpsFetchClient http,
            RssFeedParser rss,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.sources = sources;
        this.index = index;
        this.http = http;
        this.rss = rss;
        this.events = events;
    }

    public ManagementSourcePreviewDto preview(ManagementSourceDraftRequest request) {
        return check(request, null, true);
    }

    public ManagementSourcePreviewDto test(String code) {
        String endpoint = jdbc.query("""
                SELECT endpoint FROM ingest.dim_source
                WHERE publisher_code = ? AND is_current = TRUE AND endpoint IS NOT NULL
                ORDER BY source_code
                FETCH FIRST 1 ROW ONLY
                """, rs -> rs.next() ? rs.getString("endpoint") : null, code);
        if (endpoint == null) {
            Integer publishers = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE",
                    Integer.class, code);
            if (publishers == null || publishers == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found");
            }
            return new ManagementSourcePreviewDto(false, null, null, List.of("NOT_CONFIGURED"), null, false, List.of());
        }
        Fetch fetch = fetch(endpoint);
        return new ManagementSourcePreviewDto(fetch.errors.isEmpty(), null, endpoint, fetch.errors, fetch.status, false, fetch.articles);
    }

    @Transactional
    public ManagementNewsSourceDetailDto create(ManagementSourceDraftRequest request, String actor) {
        ManagementSourcePreviewDto checked = check(request, null, true);
        if (!checked.ok()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, checked.errors().get(0));
        }
        String who = actor(actor);
        Instant now = Instant.now();
        String name = request.name().trim();
        String code = uniqueCode(slug(name));
        insertPublisher(code, name, who, now);
        jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, 1)
                """, code, checked.website(), Rates.ts(now), Rates.ts(now), who, who);
        insertFeed(code + "-feed", code, checked.feedUrl(), false, false, false, null, null,
                request.pollIntervalSeconds(), who, now);
        if (hasLean(request.lean())) {
            storeRating(code, checked.website(), name, Bias.valueOf(request.lean().trim()), request.evidenceUrl(), request.note(), who, now);
        }
        record(who, "SOURCE_REGISTERED", code, name, "Registered", name, now);
        index.changed();
        events.publishEvent(new ManagementChanged("SOURCE_APPROVAL_CHANGED", "SOURCES", null, null, code));
        return sources.detail(code);
    }

    @Transactional
    public ManagementNewsSourceDetailDto edit(String code, ManagementSourceDraftRequest request, String actor) {
        requirePublisher(code);
        ManagementSourcePreviewDto checked = check(request, code, true);
        if (!checked.ok()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, checked.errors().get(0));
        }
        String who = actor(actor);
        Instant now = Instant.now();
        String name = request.name().trim();
        rewritePublisher(code, name, checked.website(), who, now);
        for (FeedRow feed : currentFeeds(code)) {
            rewrite(feed, feed.approved, feed.enabled, feed.paused, feed.rejectedAt, checked.feedUrl(),
                    request.pollIntervalSeconds(), who, now);
        }
        record(who, "SOURCE_EDITED", null, name, "Edited " + code, code, now);
        index.changed();
        events.publishEvent(new ManagementChanged("SOURCE_APPROVAL_CHANGED", "SOURCES", null, null, code));
        return sources.detail(code);
    }

    @Transactional
    public ManagementNewsSourceDetailDto rate(String code, ManagementSourceDraftRequest request, String actor) {
        String website = primaryWebsite(code);
        String name = publisherName(code);
        String who = actor(actor);
        Instant now = Instant.now();
        Bias lean = hasLean(request.lean()) ? Bias.valueOf(request.lean().trim()) : null;
        if (lean != null && lean.side() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "RATING_NEEDS_EVIDENCE");
        }
        if (lean != null && !https(request.evidenceUrl())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "RATING_NEEDS_EVIDENCE");
        }
        storeRating(code, website, name, lean, request == null ? null : request.evidenceUrl(), request == null ? null : request.note(), who, now);
        index.changed();
        events.publishEvent(new ManagementChanged("LEAN_CHANGED", "SOURCES", null, null, code));
        return sources.detail(code);
    }

    @Transactional
    public ManagementNewsSourceDetailDto pause(String code, String actor) {
        return setCollection(code, actor, true);
    }

    @Transactional
    public ManagementNewsSourceDetailDto resume(String code, String actor) {
        return setCollection(code, actor, false);
    }

    @Transactional
    public ManagementNewsSourceDetailDto reject(String code, String actor) {
        List<FeedRow> feeds = currentFeeds(code);
        if (feeds.isEmpty()) {
            requirePublisher(code);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NOT_CONFIGURED");
        }
        String who = actor(actor);
        Instant now = Instant.now();
        for (FeedRow feed : feeds) {
            rewrite(feed, false, false, false, now, feed.endpoint, feed.interval, who, now);
        }
        index.changed();
        events.publishEvent(new ManagementChanged("SOURCE_APPROVAL_CHANGED", "SOURCES", null, null, code));
        return sources.detail(code);
    }

    private ManagementNewsSourceDetailDto setCollection(String code, String actor, boolean pause) {
        List<FeedRow> feeds = currentFeeds(code);
        if (feeds.isEmpty()) {
            requirePublisher(code);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NOT_CONFIGURED");
        }
        if (!pause && feeds.stream().noneMatch(feed -> feed.approved)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NOT_APPROVED");
        }
        String who = actor(actor);
        Instant now = Instant.now();
        for (FeedRow feed : feeds) {
            boolean enabled = !pause && feed.approved;
            rewrite(feed, feed.approved, enabled, pause, feed.rejectedAt, feed.endpoint, feed.interval, who, now);
            if (enabled) {
                ensureLease(feed.code, now);
            }
        }
        index.changed();
        events.publishEvent(new ManagementChanged("SOURCE_APPROVAL_CHANGED", "SOURCES", null, null, code));
        return sources.detail(code);
    }

    private ManagementSourcePreviewDto check(ManagementSourceDraftRequest request, String except, boolean fetchFeed) {
        List<String> errors = new ArrayList<>();
        if (request == null || request.name() == null || request.name().trim().length() < 2) {
            errors.add("MISSING_NAME");
        }
        if (request != null && request.pollIntervalSeconds() != null && !INTERVALS.contains(request.pollIntervalSeconds())) {
            errors.add("BAD_FREQUENCY");
        }
        if (request != null && request.pollIntervalSeconds() == null) {
            errors.add("BAD_FREQUENCY");
        }
        String website = request == null ? null : httpsHost(request.website(), errors, "website");
        String feed = request == null ? null : httpsUrl(request.feedUrl(), errors);
        if (hasLean(request == null ? null : request.lean()) && !https(request.evidenceUrl())) {
            errors.add("RATING_NEEDS_EVIDENCE");
        }
        if (request != null && request.lean() != null && !request.lean().isBlank() && !knownLean(request.lean())) {
            errors.add("RATING_NEEDS_EVIDENCE");
        }
        boolean duplicate = false;
        if (website != null && request != null && request.name() != null) {
            duplicate = duplicate(request.name(), website, except);
            if (duplicate) {
                errors.add(duplicateDomain(website, except) ? "DUPLICATE_DOMAIN" : "DUPLICATE_NAME");
            }
        }
        if (!errors.isEmpty() || !fetchFeed || feed == null) {
            return new ManagementSourcePreviewDto(false, website, feed, List.copyOf(errors), null, duplicate, List.of());
        }
        Fetch fetched = fetch(feed);
        errors.addAll(fetched.errors);
        return new ManagementSourcePreviewDto(errors.isEmpty(), website, feed, List.copyOf(errors), fetched.status, duplicate, fetched.articles);
    }

    private Fetch fetch(String feed) {
        try {
            var response = http.get(feed, null, null);
            if (response.status() < 200 || response.status() >= 300) {
                return Fetch.failed(List.of("HTTP_ERROR"), response.status());
            }
            List<ManagementSourceArticlePreviewDto> articles = new ArrayList<>();
            for (PreparedItem item : rss.items(response.body(), feed)) {
                if (item.rejected() || item.headline() == null || item.headline().isBlank()) {
                    continue;
                }
                articles.add(new ManagementSourceArticlePreviewDto(
                        item.headline(), item.canonicalUrl(), Rates.iso(item.publishedAt())));
                if (articles.size() == PREVIEW_LIMIT) {
                    break;
                }
            }
            if (articles.isEmpty()) {
                return Fetch.failed(List.of("EMPTY_FEED"), response.status());
            }
            return new Fetch(List.of(), response.status(), articles);
        } catch (IngestFetchException exception) {
            String code = switch (exception.getMessage() == null ? "" : exception.getMessage()) {
                case "https-only", "broken-url" -> "NOT_HTTPS";
                case "private-address", "blocked-host" -> "PRIVATE_ADDRESS";
                case "dtd-refused" -> "UNSUPPORTED_FEED";
                default -> "FETCH_FAILED";
            };
            return Fetch.failed(List.of(code), null);
        }
    }

    private boolean duplicate(String name, String website, String except) {
        return duplicateDomain(website, except) || duplicateName(name, except);
    }

    private boolean duplicateDomain(String website, String except) {
        String host = website.toLowerCase(Locale.ROOT);
        String registrable = DomainUtil.registrableDomain("https://" + host);
        List<String> domains = jdbc.query("""
                SELECT d.domain FROM ingest.dim_publisher_domain d
                JOIN ingest.dim_publisher p ON p.publisher_code = d.publisher_code AND p.is_current = TRUE
                WHERE (? IS NULL OR d.publisher_code <> ?)
                """, (rs, row) -> rs.getString("domain"), except, except);
        for (String domain : domains) {
            if (domain == null) {
                continue;
            }
            String stored = domain.toLowerCase(Locale.ROOT);
            if (stored.equals(host) || (registrable != null && stored.equals(registrable))) {
                return true;
            }
        }
        return false;
    }

    private boolean duplicateName(String name, String except) {
        String folded = ManagementSourceService.normalizedName(name);
        List<String> names = jdbc.query("""
                SELECT name FROM ingest.dim_publisher
                WHERE is_current = TRUE AND (? IS NULL OR publisher_code <> ?)
                """, (rs, row) -> rs.getString("name"), except, except);
        return names.stream().anyMatch(existing -> ManagementSourceService.normalizedName(existing).equals(folded) && !folded.isBlank());
    }

    private void storeRating(
            String code, String website, String name, Bias lean, String evidence, String note, String actor, Instant now) {
        String domain = DomainUtil.registrableDomain("https://" + website);
        if (domain == null) {
            domain = website;
        }
        String bias = lean == null ? "UNTRACKED" : lean.name();
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM PUBLIC.dim_outlet WHERE domain = ?", Integer.class, domain);
        if (existing != null && existing > 0) {
            jdbc.update("UPDATE PUBLIC.dim_outlet SET bias = ?, name = ? WHERE domain = ?", bias, name, domain);
        } else if (lean != null) {
            jdbc.update("INSERT INTO PUBLIC.dim_outlet (domain, name, bias) VALUES (?, ?, ?)", domain, name, bias);
        }
        jdbc.update("""
                INSERT INTO ingest.fact_source_rating (publisher_code, lean, evidence_url, note, reviewed_at, actor)
                VALUES (?, ?, ?, ?, ?, ?)
                """, code, lean == null ? null : lean.name(), trim(evidence, 2000), trim(note, 2000), Rates.ts(now), actor);
        record(actor, "SET_LEAN", null, lean == null ? "UNRATED" : lean.name(), "Rating " + code, name, now);
    }

    private void rewritePublisher(String code, String name, String website, String actor, Instant now) {
        Long key = jdbc.query("""
                SELECT publisher_key FROM ingest.dim_publisher
                WHERE publisher_code = ? AND is_current = TRUE
                """, rs -> rs.next() ? rs.getLong("publisher_key") : null, code);
        if (key == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found");
        }
        jdbc.update("""
                UPDATE ingest.dim_publisher
                SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = ?, record_version = record_version + 1
                WHERE publisher_key = ?
                """, Rates.ts(now), Rates.ts(now), actor, key);
        insertPublisher(code, name, actor, now);
        jdbc.update("DELETE FROM ingest.dim_publisher_domain WHERE publisher_code = ?", code);
        jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, 1)
                """, code, website, Rates.ts(now), Rates.ts(now), actor, actor);
    }

    private void insertPublisher(String code, String name, String actor, Instant now) {
        jdbc.update("""
                INSERT INTO ingest.dim_publisher (
                    publisher_code, name, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, TRUE, ?, ?, ?, ?, ?, 1)
                """, code, name, Rates.ts(now), Rates.ts(now), Rates.ts(now), actor, actor);
    }

    private void rewrite(
            FeedRow feed, boolean approved, boolean enabled, boolean paused, Instant rejectedAt, String endpoint,
            Integer interval, String actor, Instant now) {
        jdbc.update("""
                UPDATE ingest.dim_source
                SET is_current = FALSE, valid_to = ?, updated_at = ?, updated_by = ?, record_version = record_version + 1
                WHERE source_key = ?
                """, Rates.ts(now), Rates.ts(now), actor, feed.key);
        insertFeed(feed.code, feed.publisher, endpoint, approved, enabled, paused, feed.reviewedAt, rejectedAt, interval, actor, now);
    }

    private void insertFeed(
            String sourceCode, String publisher, String endpoint, boolean approved, boolean enabled, boolean paused,
            Instant reviewedAt, Instant rejectedAt, Integer interval, String actor, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO ingest.dim_source (
                        source_code, publisher_code, kind, endpoint, credential_env,
                        approved, reviewed_at, enabled, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, record_version,
                        poll_interval_seconds, paused_by_admin, rejected_at)
                    VALUES (?, ?, 'RSS', ?, NULL, ?, ?, ?, TRUE, ?, ?, ?, ?, ?, 1, ?, ?, ?)
                    """, new String[] {"source_key"});
            statement.setString(1, sourceCode);
            statement.setString(2, publisher);
            statement.setString(3, endpoint);
            statement.setBoolean(4, approved);
            statement.setObject(5, Rates.ts(approved ? (reviewedAt == null ? now : reviewedAt) : reviewedAt).getValue());
            statement.setBoolean(6, enabled);
            statement.setObject(7, Rates.ts(now).getValue());
            statement.setObject(8, Rates.ts(now).getValue());
            statement.setObject(9, Rates.ts(now).getValue());
            statement.setString(10, actor);
            statement.setString(11, actor);
            if (interval == null) {
                statement.setObject(12, null);
            } else {
                statement.setInt(12, interval);
            }
            statement.setBoolean(13, paused);
            statement.setObject(14, Rates.ts(rejectedAt).getValue());
            return statement;
        }, keys);
    }

    private void ensureLease(String sourceCode, Instant now) {
        jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                SELECT ?, NULL, NULL, 0, ?, ?, 'management', 'management', NULL, 1
                WHERE NOT EXISTS (SELECT 1 FROM ingest.ops_source_lease WHERE source_code = ?)
                """, sourceCode, Rates.ts(now), Rates.ts(now), sourceCode);
    }

    private List<FeedRow> currentFeeds(String code) {
        return jdbc.query("""
                SELECT source_key, source_code, publisher_code, endpoint, approved, enabled, reviewed_at,
                       poll_interval_seconds, paused_by_admin, rejected_at
                FROM ingest.dim_source
                WHERE publisher_code = ? AND is_current = TRUE
                ORDER BY source_code
                """, (rs, row) -> new FeedRow(
                rs.getLong("source_key"),
                rs.getString("source_code"),
                rs.getString("publisher_code"),
                rs.getString("endpoint"),
                rs.getBoolean("approved"),
                rs.getBoolean("enabled"),
                Rates.instant(rs, "reviewed_at"),
                (Integer) rs.getObject("poll_interval_seconds"),
                rs.getBoolean("paused_by_admin"),
                Rates.instant(rs, "rejected_at")), code);
    }

    private void requirePublisher(String code) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE",
                Integer.class, code);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found");
        }
    }

    private String primaryWebsite(String code) {
        requirePublisher(code);
        String domain = jdbc.query("""
                SELECT domain FROM ingest.dim_publisher_domain WHERE publisher_code = ? ORDER BY domain FETCH FIRST 1 ROW ONLY
                """, rs -> rs.next() ? rs.getString("domain") : null, code);
        if (domain == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NOT_CONFIGURED");
        }
        return domain;
    }

    private String publisherName(String code) {
        return jdbc.query("""
                SELECT name FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE
                """, rs -> rs.next() ? rs.getString("name") : code, code);
    }

    private String uniqueCode(String base) {
        String code = base;
        int suffix = 2;
        while (taken(code)) {
            code = base + "-" + suffix;
            suffix++;
        }
        return code;
    }

    private boolean taken(String code) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ?", Integer.class, code);
        return count != null && count > 0;
    }

    private void record(String actor, String action, String previous, String updated, String reason, String sourceName, Instant now) {
        jdbc.update("""
                INSERT INTO cluster.fact_admin_action (
                    administrator, action, occurred_at, previous_value, updated_value, reason,
                    reversible, event_keys)
                VALUES (?, ?, ?, ?, ?, ?, FALSE, ?)
                """, actor, action, Rates.ts(now), previous, trim(updated, 4000), trim(reason, 4000), trim(sourceName, 4000));
    }

    private static String httpsHost(String raw, List<String> errors, String ignored) {
        String url = httpsUrl(raw, errors);
        if (url == null) {
            return null;
        }
        String host = DomainUtil.publisherHost(url);
        if (host == null || host.isBlank()) {
            errors.add("NOT_HTTPS");
            return null;
        }
        return host;
    }

    private static String httpsUrl(String raw, List<String> errors) {
        if (raw == null || raw.isBlank()) {
            errors.add("NOT_HTTPS");
            return null;
        }
        String trimmed = raw.trim();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException exception) {
            errors.add("NOT_HTTPS");
            return null;
        }
        if (uri.getScheme() == null || !uri.getScheme().equalsIgnoreCase("https") || uri.getHost() == null) {
            errors.add("NOT_HTTPS");
            return null;
        }
        if (trimmed.length() > 2000) {
            errors.add("NOT_HTTPS");
            return null;
        }
        return trimmed;
    }

    private static boolean https(String raw) {
        List<String> errors = new ArrayList<>();
        return httpsUrl(raw, errors) != null && errors.isEmpty();
    }

    private static boolean hasLean(String lean) {
        return knownLean(lean);
    }

    private static boolean knownLean(String lean) {
        if (lean == null || lean.isBlank()) {
            return false;
        }
        try {
            Bias bias = Bias.valueOf(lean.trim());
            return bias.side() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    static String slug(String name) {
        String folded = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (folded.length() > 48) {
            folded = folded.substring(0, 48).replaceAll("-$", "");
        }
        return folded.length() < 2 ? "source" : folded;
    }

    private static String actor(String actor) {
        if (actor == null || actor.isBlank()) {
            return "admin";
        }
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private record FeedRow(
            long key,
            String code,
            String publisher,
            String endpoint,
            boolean approved,
            boolean enabled,
            Instant reviewedAt,
            Integer interval,
            boolean paused,
            Instant rejectedAt) {
    }

    private record Fetch(List<String> errors, Integer status, List<ManagementSourceArticlePreviewDto> articles) {
        static Fetch failed(List<String> errors, Integer status) {
            return new Fetch(errors, status, List.of());
        }
    }
}
