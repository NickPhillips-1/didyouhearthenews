package com.newsrater.management;

import com.newsrater.dto.ManagementActivityDetailDto;
import com.newsrater.dto.ManagementActivityFeedDto;
import com.newsrater.dto.ManagementActivityItemDto;
import com.newsrater.dto.ManagementActivitySummaryDto;
import com.newsrater.dto.ManagementActivityVolumeDto;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Recent activity, newest first, merged from the decision log, coverage history, Management changes,
 * collection runs, feed approval versions, algorithm versions, and performance alerts. Each source is
 * read newest-first with a limit; the cursor is the last item's time and id.
 */
@Service
public class ManagementActivityService {

    static final Set<String> CATEGORIES = Set.of(
            "COLLECTION", "GROUPING", "PUBLISHING", "COVERAGE", "CORRECTIONS", "SOURCES", "ALGORITHM", "ERRORS", "CONFIG");
    private static final Set<String> FOCUSES = Set.of(
            "ALL", "IMPORTANT", "MANUAL", "ERRORS", "STORIES", "ARTICLES");
    private static final Set<String> SEVERITIES = Set.of("ERROR", "WARNING");
    private static final ThreadLocal<Instant> FROM = new ThreadLocal<>();
    private static final Comparator<ManagementActivityItemDto> NEWEST = Comparator
            .comparing((ManagementActivityItemDto item) -> Instant.parse(item.at())).reversed()
            .thenComparing(ManagementActivityItemDto::id, Comparator.reverseOrder());

    private final JdbcTemplate jdbc;
    private final ManagementIndex index;

    public ManagementActivityService(JdbcTemplate jdbc, ManagementIndex index) {
        this.jdbc = jdbc;
        this.index = index;
    }

    public ManagementActivityFeedDto feed(
            String category, String q, String storyRef, Boolean automatic, String before, int size) {
        return search(category, q, storyRef, automatic, before, size, null, null, null, null, null, null, null, false);
    }

    public ManagementActivityFeedDto search(
            String category, String q, String storyRef, Boolean automatic, String before, int size,
            String focus, Instant from, Instant to, String severity, String service, String source,
            String algorithm, boolean technical) {
        if (category != null && !category.isBlank() && !CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown category.");
        }
        if (focus != null && !focus.isBlank() && !FOCUSES.contains(focus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown focus.");
        }
        if (severity != null && !severity.isBlank() && !SEVERITIES.contains(severity)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown severity.");
        }
        if (service != null && !service.isBlank() && !CATEGORIES.contains(service)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown service.");
        }
        if (from != null && to != null && to.isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end is before the start.");
        }
        int pageSize = size <= 0 ? 50 : Math.min(size, 100);
        Cursor cursor = Cursor.decode(before);
        Instant until = cursor == null ? Instant.now().plusSeconds(1) : cursor.at();
        if (to != null && to.isBefore(until)) {
            until = to;
        }
        Scope scope = scope(storyRef);
        String needle = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        int limit = pageSize + 40;
        String wanted = category == null || category.isBlank() ? null : category;
        FROM.set(from);
        try {
            List<ManagementActivityItemDto> items = load(wanted, until, limit, scope, needle, automatic);
            List<ManagementActivityItemDto> ordered = items.stream()
                    .filter(item -> item.type() != null && item.category() != null)
                    .filter(item -> wanted == null || wanted.equals(item.category()))
                    .filter(item -> cursor == null || cursor.isAfter(item))
                    .sorted(NEWEST)
                    .toList();
            if (!technical) {
                ordered = ordered.stream().filter(item -> !ActivityPresentation.noopCoverage(item)).toList();
                if (wanted == null) {
                    ordered = ActivityPresentation.group(ordered);
                }
            }
            ordered = ordered.stream()
                    .filter(item -> matches(item, focus, severity, service, source, algorithm))
                    .toList();
            List<ManagementActivityItemDto> page = ordered.size() > pageSize ? ordered.subList(0, pageSize) : ordered;
            String next = ordered.size() > pageSize ? Cursor.encode(page.get(page.size() - 1)) : null;
            return new ManagementActivityFeedDto(List.copyOf(page), next);
        } finally {
            FROM.remove();
        }
    }

    private List<ManagementActivityItemDto> load(
            String wanted, Instant until, int limit, Scope scope, String needle, Boolean automatic) {
        List<ManagementActivityItemDto> items = new ArrayList<>();
        if (wants(wanted, "GROUPING", "PUBLISHING", "CORRECTIONS")) {
            items.addAll(audits(until, limit, scope, needle, automatic));
        }
        if (wants(wanted, "COVERAGE")) {
            items.addAll(coverage(until, limit, scope, automatic));
        }
        if (wants(wanted, "CORRECTIONS", "SOURCES", "CONFIG") && !Boolean.TRUE.equals(automatic)) {
            items.addAll(changes(until, limit, scope, needle));
        }
        if (scope == null) {
            if (!Boolean.FALSE.equals(automatic) && wants(wanted, "COLLECTION", "ERRORS")) {
                items.addAll(runs(until, limit, needle));
            }
            if (!Boolean.FALSE.equals(automatic) && wants(wanted, "SOURCES")) {
                items.addAll(approvals(until, limit, needle));
            }
            if (!Boolean.FALSE.equals(automatic) && wants(wanted, "ALGORITHM")) {
                items.addAll(versions(until, limit));
                items.addAll(alerts(until, limit));
            }
            if (!Boolean.TRUE.equals(automatic) && wants(wanted, "CORRECTIONS")) {
                items.addAll(evaluations(until, limit, needle));
            }
            if (!Boolean.FALSE.equals(automatic) && wants(wanted, "ERRORS")) {
                items.addAll(jobs(until, limit));
            }
            if (!Boolean.TRUE.equals(automatic) && wants(wanted, "CONFIG", "ALGORITHM")) {
                items.addAll(configs(until, limit, needle));
            }
        }
        return items;
    }

    private static boolean wants(String wanted, String... categories) {
        if (wanted == null) {
            return true;
        }
        for (String category : categories) {
            if (category.equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private Scope scope(String storyRef) {
        if (storyRef == null || storyRef.isBlank()) {
            return null;
        }
        if (Refs.parse(storyRef) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown story.");
        }
        ManagementIndex.Entry entry = ManagementStoryService.resolve(index.snapshot(), storyRef);
        if (entry == null) {
            return new Scope(-1L, -1L);
        }
        return new Scope(entry.storyKey() == null ? -1L : entry.storyKey(), entry.eventKey() == null ? -1L : entry.eventKey());
    }

    private List<ManagementActivityItemDto> audits(Instant until, int limit, Scope scope, String needle, Boolean automatic) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("""
                a.action <> 'BRIEFING' AND NOT (a.action = 'REVIEW' AND a.actor <> 'cluster') AND a.occurred_at <= ?
                """);
        args.add(Rates.ts(until));
        if (scope != null) {
            where.append(" AND a.event_key = ?");
            args.add(scope.eventKey());
        }
        if (automatic != null) {
            where.append(automatic ? " AND a.actor = 'cluster'" : " AND a.actor <> 'cluster'");
        }
        if (needle != null) {
            where.append("""
                     AND (LOWER(COALESCE(fa.headline, f.headline, '')) LIKE ?
                          OR LOWER(COALESCE(s.title, e.core_headline, '')) LIKE ?
                          OR LOWER(COALESCE(p.name, d.publisher_code, '')) LIKE ?
                          OR LOWER(COALESCE(a.correlation_id, '')) LIKE ?
                          OR LOWER(COALESCE(a.algorithm_version, '')) LIKE ?
                          OR CAST(a.audit_key AS VARCHAR) = ?
                          OR CAST(a.article_key AS VARCHAR) = ?
                          OR CAST(d.run_key AS VARCHAR) = ?
                          OR ('s' || COALESCE(CAST(e.story_key AS VARCHAR), '')) = ?
                          OR ('e' || COALESCE(CAST(a.event_key AS VARCHAR), '')) = ?)
                    """);
            String exact = exact(needle);
            args.add(needle);
            args.add(needle);
            args.add(needle);
            args.add(needle);
            args.add(needle);
            args.add(exact);
            args.add(exact);
            args.add(exact);
            args.add(exact);
            args.add(exact);
        }
        since(where, args, "a.occurred_at");
        args.add(limit);
        return jdbc.query("""
                SELECT a.audit_key, a.action, a.actor, a.event_key, a.article_key, a.occurred_at, a.prior_state,
                       a.correlation_id, a.algorithm_version, d.run_key AS job_key, d.publisher_code,
                       e.story_key, COALESCE(s.title, e.title_override, e.core_headline) AS story_headline,
                       COALESCE(fa.headline, f.headline) AS article_headline,
                       COALESCE(p.name, d.publisher_code) AS source_name
                FROM cluster.fact_audit a
                LEFT JOIN cluster.dim_event e ON e.event_key = a.event_key
                LEFT JOIN PUBLIC.dim_story s ON s.story_key = e.story_key
                LEFT JOIN ingest.dim_article d ON d.article_key = a.article_key
                LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key AND f.embedder_version = 'hashing-v1'
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = d.publisher_code AND p.is_current = TRUE
                WHERE %s
                ORDER BY a.occurred_at DESC, a.audit_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> {
            String actor = rs.getString("actor");
            boolean auto = "cluster".equals(actor);
            String type = ActivityTypes.type(rs.getString("action"), actor);
            Long storyKey = Rates.nullableLong(rs, "story_key");
            Long eventKey = Rates.nullableLong(rs, "event_key");
            return ManagementActivityItemDto.of(
                    "audit-" + rs.getLong("audit_key"),
                    type,
                    ActivityTypes.category(type, auto),
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    auto,
                    auto ? null : actor,
                    storyKey != null ? Refs.story(storyKey) : eventKey == null ? null : Refs.event(eventKey),
                    storyKey,
                    rs.getString("story_headline"),
                    Rates.nullableLong(rs, "article_key"),
                    rs.getString("article_headline"),
                    rs.getString("source_name"),
                    null,
                    auto ? null : rs.getString("prior_state"),
                    null).with(
                    severity(type), null, rs.getString("correlation_id"), job(rs),
                    rs.getString("algorithm_version"), null, null,
                    storyKey != null || eventKey != null ? "STORY" : "ARTICLE",
                    ActivityTypes.category(type, auto), rs.getString("publisher_code"));
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> coverage(Instant until, int limit, Scope scope, Boolean automatic) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("d.reason_code <> 'BASELINE' AND d.occurred_at <= ?");
        args.add(Rates.ts(until));
        if (scope != null) {
            where.append(" AND (d.story_key = ? OR d.event_key = ?)");
            args.add(scope.storyKey());
            args.add(scope.eventKey());
        }
        if (automatic != null) {
            where.append(automatic ? " AND d.reason_code NOT IN ('CATALOG', 'RECALCULATE')"
                    : " AND d.reason_code IN ('CATALOG', 'RECALCULATE')");
        }
        since(where, args, "d.occurred_at");
        args.add(limit);
        return jdbc.query("""
                SELECT d.distribution_key, d.story_key, d.event_key, d.reason_code, d.occurred_at, d.correlation_id,
                       d.article_key, d.left_pct, d.center_pct, d.right_pct, d.left_count, d.lean_left_count,
                       d.center_count, d.lean_right_count, d.right_count, d.untracked_count, d.tracked_total, s.title,
                       x.distribution_key AS previous_key, x.left_pct AS prev_left_pct, x.center_pct AS prev_center_pct,
                       x.right_pct AS prev_right_pct, x.left_count AS prev_left, x.lean_left_count AS prev_lean_left,
                       x.center_count AS prev_center, x.lean_right_count AS prev_lean_right, x.right_count AS prev_right,
                       x.untracked_count AS prev_untracked, x.tracked_total AS prev_tracked
                FROM cluster.fact_distribution d
                LEFT JOIN PUBLIC.dim_story s ON s.story_key = d.story_key
                LEFT JOIN cluster.fact_distribution x ON x.distribution_key = (
                    SELECT MAX(p.distribution_key) FROM cluster.fact_distribution p
                    WHERE ((d.story_key IS NOT NULL AND p.story_key = d.story_key)
                        OR (d.story_key IS NULL AND p.event_key = d.event_key))
                      AND p.distribution_key < d.distribution_key)
                WHERE %s
                ORDER BY d.occurred_at DESC, d.distribution_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> {
            boolean auto = !List.of("CATALOG", "RECALCULATE").contains(rs.getString("reason_code"));
            Long storyKey = Rates.nullableLong(rs, "story_key");
            Long eventKey = Rates.nullableLong(rs, "event_key");
            String updated = ActivityCoverage.encode(
                    rs.getInt("left_pct"), rs.getInt("center_pct"), rs.getInt("right_pct"),
                    rs.getInt("left_count"), rs.getInt("lean_left_count"), rs.getInt("center_count"),
                    rs.getInt("lean_right_count"), rs.getInt("right_count"),
                    rs.getInt("untracked_count"), rs.getInt("tracked_total"));
            String previous = Rates.nullableLong(rs, "previous_key") == null ? null : ActivityCoverage.encode(
                    rs.getInt("prev_left_pct"), rs.getInt("prev_center_pct"), rs.getInt("prev_right_pct"),
                    rs.getInt("prev_left"), rs.getInt("prev_lean_left"), rs.getInt("prev_center"),
                    rs.getInt("prev_lean_right"), rs.getInt("prev_right"),
                    rs.getInt("prev_untracked"), rs.getInt("prev_tracked"));
            return ManagementActivityItemDto.of(
                    "coverage-" + rs.getLong("distribution_key"),
                    "COVERAGE_UPDATED",
                    "COVERAGE",
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    auto,
                    null,
                    storyKey != null ? Refs.story(storyKey) : eventKey == null ? null : Refs.event(eventKey),
                    storyKey,
                    rs.getString("title"),
                    Rates.nullableLong(rs, "article_key"),
                    null,
                    null,
                    null,
                    previous,
                    updated).with(null, rs.getString("reason_code"), rs.getString("correlation_id"), null, null,
                    null, null, "STORY", "COVERAGE", null);
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> changes(Instant until, int limit, Scope scope, String needle) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("""
                c.occurred_at <= ?
                AND (c.action IN ('EDIT_HEADLINE', 'HIDE_STORY', 'PUBLISH_STORY', 'OUTLET_BIAS', 'SET_LEAN',
                     'SOURCE_REGISTERED', 'SOURCE_EDITED')
                     OR (c.action = 'UNDO' AND u.action IN ('EDIT_HEADLINE', 'HIDE_STORY', 'PUBLISH_STORY')))
                """);
        args.add(Rates.ts(until));
        if (scope != null) {
            where.append("""
                     AND ((',' || COALESCE(c.story_keys, '') || ',') LIKE ?
                          OR (',' || COALESCE(c.event_keys, '') || ',') LIKE ?)
                    """);
            args.add("%," + scope.storyKey() + ",%");
            args.add("%," + scope.eventKey() + ",%");
        }
        if (needle != null) {
            where.append("""
                     AND (LOWER(COALESCE(c.updated_value, '')) LIKE ?
                          OR LOWER(COALESCE(c.previous_value, '')) LIKE ?
                          OR LOWER(COALESCE(c.reason, '')) LIKE ?
                          OR CAST(c.action_key AS VARCHAR) = ?)
                    """);
            args.add(needle);
            args.add(needle);
            args.add(needle);
            args.add(exact(needle));
        }
        since(where, args, "c.occurred_at");
        args.add(limit);
        return jdbc.query("""
                SELECT c.action_key, c.administrator, c.action, c.occurred_at, c.previous_value, c.updated_value,
                       c.reason, c.story_keys, c.event_keys, u.action AS undone
                FROM cluster.fact_admin_action c
                LEFT JOIN cluster.fact_admin_action u ON u.action_key = c.undo_of
                WHERE %s
                ORDER BY c.occurred_at DESC, c.action_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> {
            String action = rs.getString("action");
            String undone = rs.getString("undone");
            String type = switch (action) {
                case "EDIT_HEADLINE" -> "HEADLINE_EDITED";
                case "HIDE_STORY" -> "STORY_HIDDEN";
                case "PUBLISH_STORY" -> "STORY_SHOWN";
                case "OUTLET_BIAS", "SET_LEAN" -> "LEAN_CHANGED";
                case "SOURCE_REGISTERED" -> "SOURCE_REGISTERED";
                case "SOURCE_EDITED" -> "SOURCE_EDITED";
                case "UNDO" -> "HIDE_STORY".equals(undone) ? "STORY_SHOWN"
                        : "PUBLISH_STORY".equals(undone) ? "STORY_HIDDEN" : "HEADLINE_EDITED";
                default -> null;
            };
            Long storyKey = first(rs.getString("story_keys"));
            Long eventKey = first(rs.getString("event_keys"));
            boolean lean = "LEAN_CHANGED".equals(type);
            boolean namedSource = lean || "SOURCE_REGISTERED".equals(type) || "SOURCE_EDITED".equals(type);
            ManagementIndex.Entry entry = storyKey != null ? index.snapshot().byStory(storyKey)
                    : index.snapshot().byEvent(eventKey);
            return ManagementActivityItemDto.of(
                    "change-" + rs.getLong("action_key"),
                    type,
                    ActivityTypes.category(type, false),
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    false,
                    rs.getString("administrator"),
                    namedSource ? null : entry != null ? entry.ref() : storyKey != null ? Refs.story(storyKey)
                            : eventKey == null ? null : Refs.event(eventKey),
                    namedSource ? null : storyKey,
                    namedSource || entry == null ? null : entry.headline(),
                    null,
                    null,
                    namedSource ? rs.getString("event_keys") : null,
                    null,
                    rs.getString("previous_value"),
                    rs.getString("updated_value")).with(
                    null, rs.getString("reason"), null, null, null, null, null,
                    namedSource ? "SOURCE" : "STORY", ActivityTypes.category(type, false),
                    namedSource ? rs.getString("event_keys") : null);
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> runs(Instant until, int limit, String needle) {
        List<Object> args = new ArrayList<>();
        args.add(Rates.ts(until));
        String filter = "";
        if (needle != null) {
            filter = """
                     AND (LOWER(COALESCE(p.name, '')) LIKE ? OR LOWER(r.source_code) LIKE ?
                          OR LOWER(COALESCE(r.correlation_id, '')) LIKE ? OR CAST(r.run_key AS VARCHAR) = ?)
                    """;
            args.add(needle);
            args.add(needle);
            args.add(needle);
            args.add(exact(needle));
        }
        if (FROM.get() != null) {
            filter += " AND r.finished_at >= ?";
            args.add(Rates.ts(FROM.get()));
        }
        args.add(limit);
        return jdbc.query("""
                SELECT r.run_key, r.source_code, r.status, r.finished_at, r.failure_code, r.correlation_id,
                       s.publisher_code,
                       COALESCE(p.name, s.publisher_code, r.source_code) AS source_name,
                       (SELECT COUNT(*) FROM ingest.dim_article a WHERE a.run_key = r.run_key) AS new_articles,
                       (SELECT q.status FROM ingest.fact_ingestion_run q
                         WHERE q.source_code = r.source_code AND q.finished_at < r.finished_at
                         ORDER BY q.finished_at DESC FETCH FIRST 1 ROW ONLY) AS previous_status,
                       (SELECT q.status FROM ingest.fact_ingestion_run q
                         WHERE q.source_code = r.source_code AND q.finished_at < r.finished_at
                         ORDER BY q.finished_at DESC OFFSET 1 ROW FETCH NEXT 1 ROW ONLY) AS earlier_status
                FROM ingest.fact_ingestion_run r
                LEFT JOIN ingest.dim_source s ON s.source_code = r.source_code AND s.is_current = TRUE
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                WHERE r.finished_at IS NOT NULL AND r.finished_at <= ?
                  AND (r.status = 'FAILED' OR EXISTS (SELECT 1 FROM ingest.dim_article a WHERE a.run_key = r.run_key))
                  %s
                ORDER BY r.finished_at DESC, r.run_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(filter), (rs, row) -> {
            boolean failed = "FAILED".equals(rs.getString("status"));
            String type = !failed ? "ARTICLES_COLLECTED"
                    : "FAILED".equals(rs.getString("previous_status")) && !"FAILED".equals(rs.getString("earlier_status"))
                    ? "SOURCE_STOPPED" : "COLLECTION_FAILED";
            return ManagementActivityItemDto.of(
                    "run-" + rs.getLong("run_key"),
                    type,
                    ActivityTypes.category(type, true),
                    Rates.iso(Rates.instant(rs, "finished_at")),
                    true,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    rs.getString("source_name"),
                    failed ? null : rs.getLong("new_articles"),
                    null,
                    failed ? rs.getString("failure_code") : null).with(
                    severity(type), failed ? rs.getString("failure_code") : null,
                    rs.getString("correlation_id"), String.valueOf(rs.getLong("run_key")), null, null, null,
                    "SOURCE", ActivityTypes.category(type, true), rs.getString("publisher_code"));
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> approvals(Instant until, int limit, String needle) {
        List<Object> args = new ArrayList<>();
        args.add(Rates.ts(until));
        String filter = "";
        if (needle != null) {
            filter = " AND LOWER(COALESCE(p.name, s.publisher_code)) LIKE ?";
            args.add(needle);
        }
        if (FROM.get() != null) {
            filter += " AND s.valid_from >= ?";
            args.add(Rates.ts(FROM.get()));
        }
        args.add(limit);
        return jdbc.query("""
                SELECT s.source_key, s.valid_from, s.approved, s.enabled, earlier.approved AS was_approved,
                       earlier.enabled AS was_enabled, s.rejected_at, s.updated_by, s.publisher_code,
                       COALESCE(p.name, s.publisher_code) AS source_name
                FROM ingest.dim_source s
                JOIN ingest.dim_source earlier
                  ON earlier.source_code = s.source_code AND earlier.valid_to = s.valid_from
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                WHERE (earlier.approved <> s.approved OR earlier.enabled <> s.enabled) AND s.valid_from <= ? %s
                ORDER BY s.valid_from DESC, s.source_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(filter), (rs, row) -> {
            boolean approved = rs.getBoolean("approved");
            boolean enabled = rs.getBoolean("enabled");
            boolean wasApproved = rs.getBoolean("was_approved");
            boolean wasEnabled = rs.getBoolean("was_enabled");
            boolean rejected = rs.getTimestamp("rejected_at") != null && !approved;
            String updated = rejected ? "REJECTED"
                    : approved && !enabled && wasEnabled ? "PAUSED"
                    : approved && enabled && wasApproved && !wasEnabled ? "RESUMED"
                    : approved ? "APPROVED" : "WAITING";
            String previous = wasApproved && !wasEnabled ? "PAUSED" : wasApproved ? "APPROVED" : "WAITING";
            String updatedBy = rs.getString("updated_by");
            boolean manual = updatedBy != null && updatedBy.contains("@");
            return ManagementActivityItemDto.of(
                "approval-" + rs.getLong("source_key"),
                "SOURCE_APPROVAL_CHANGED",
                "SOURCES",
                Rates.iso(Rates.instant(rs, "valid_from")),
                !manual,
                manual ? updatedBy : null,
                null,
                null,
                null,
                null,
                null,
                rs.getString("source_name"),
                null,
                previous,
                updated).with(null, null, null, null, null, null, null, "SOURCE", "SOURCES", rs.getString("publisher_code"));
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> versions(Instant until, int limit) {
        return jdbc.query("""
                SELECT v.version_key, v.version_id, v.first_seen_at,
                       (SELECT w.version_id FROM cluster.dim_algorithm_version w
                         WHERE w.first_seen_at < v.first_seen_at
                         ORDER BY w.first_seen_at DESC FETCH FIRST 1 ROW ONLY) AS previous_id
                FROM cluster.dim_algorithm_version v
                WHERE v.first_seen_at <= ?
                """ + (FROM.get() == null ? "" : " AND v.first_seen_at >= ? ") + """
                ORDER BY v.first_seen_at DESC
                FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> ManagementActivityItemDto.of(
                "version-" + rs.getLong("version_key"),
                "ALGORITHM_CHANGED",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "first_seen_at")),
                true,
                null, null, null, null, null, null, null, null,
                rs.getString("previous_id"),
                rs.getString("version_id")).with(
                null, null, null, null, rs.getString("version_id"), null, null, "ALGORITHM", "ALGORITHM", null),
                FROM.get() == null ? new Object[] {Rates.ts(until), limit} : new Object[] {Rates.ts(until), Rates.ts(FROM.get()), limit});
    }

    private List<ManagementActivityItemDto> alerts(Instant until, int limit) {
        List<ManagementActivityItemDto> items = new ArrayList<>(jdbc.query("""
                SELECT alert_key, metric_code, status, started_at FROM cluster.fact_monitor_alert
                WHERE started_at <= ?
                ORDER BY started_at DESC FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> ManagementActivityItemDto.of(
                "alert-" + rs.getLong("alert_key"),
                "PERFORMANCE_ALERT",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "started_at")),
                true,
                null, null, null, null, null, null, null, null,
                rs.getString("status"),
                rs.getString("metric_code")).with(
                "WARNING", null, null, null, null, null, null, "ALGORITHM", "ALGORITHM", null), Rates.ts(until), limit));
        items.addAll(jdbc.query("""
                SELECT alert_key, metric_code, cleared_at FROM cluster.fact_monitor_alert
                WHERE cleared_at IS NOT NULL AND cleared_at <= ?
                ORDER BY cleared_at DESC FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> ManagementActivityItemDto.of(
                "cleared-" + rs.getLong("alert_key"),
                "PERFORMANCE_ALERT_CLEARED",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "cleared_at")),
                true,
                null, null, null, null, null, null, null, null,
                null,
                rs.getString("metric_code")).with(
                null, null, null, null, null, null, null, "ALGORITHM", "ALGORITHM", null), Rates.ts(until), limit));
        return items;
    }

    private List<ManagementActivityItemDto> evaluations(Instant until, int limit, String needle) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("l.labeled_at <= ?");
        args.add(Rates.ts(until));
        if (needle != null) {
            where.append(" AND (LOWER(l.answer) LIKE ? OR LOWER(COALESCE(l.reviewer, '')) LIKE ? OR CAST(l.pair_key AS VARCHAR) = ?)");
            args.add(needle);
            args.add(needle);
            args.add(exact(needle));
        }
        since(where, args, "l.labeled_at");
        args.add(limit);
        return jdbc.query("""
                SELECT l.label_key, l.answer, l.reviewer, l.labeled_at, l.predicted_same, l.algorithm_version, l.pair_key
                FROM cluster.fact_evaluation_label l
                WHERE %s
                ORDER BY l.labeled_at DESC, l.label_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> ManagementActivityItemDto.of(
                "evaluation-" + rs.getLong("label_key"),
                "EVALUATION_RECORDED",
                "CORRECTIONS",
                Rates.iso(Rates.instant(rs, "labeled_at")),
                false,
                rs.getString("reviewer"),
                null, null, null, null, null, null, null,
                rs.getBoolean("predicted_same") ? "SAME" : "DIFFERENT",
                rs.getString("answer")).with(
                null, null, null, "pair-" + rs.getLong("pair_key"), rs.getString("algorithm_version"),
                null, null, "ALGORITHM", "CORRECTIONS", null), args.toArray());
    }

    private List<ManagementActivityItemDto> jobs(Instant until, int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("status = 'FAILED' AND finished_at IS NOT NULL AND finished_at <= ?");
        args.add(Rates.ts(until));
        since(where, args, "finished_at");
        args.add(limit);
        return jdbc.query("""
                SELECT job_key, job, finished_at, error_code
                FROM cluster.fact_job_run
                WHERE %s
                ORDER BY finished_at DESC, job_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> ManagementActivityItemDto.of(
                "job-" + rs.getLong("job_key"),
                "JOB_FAILED",
                "ERRORS",
                Rates.iso(Rates.instant(rs, "finished_at")),
                true,
                null, null, null, null, null, null, null, null,
                null,
                rs.getString("job")).with(
                "ERROR", rs.getString("error_code"), null, String.valueOf(rs.getLong("job_key")), null,
                null, null, "JOB", "ERRORS", null), args.toArray());
    }

    private List<ManagementActivityItemDto> configs(Instant until, int limit, String needle) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("occurred_at <= ?");
        args.add(Rates.ts(until));
        if (needle != null) {
            where.append(" AND (LOWER(setting_key) LIKE ? OR LOWER(COALESCE(actor, '')) LIKE ?)");
            args.add(needle);
            args.add(needle);
        }
        since(where, args, "occurred_at");
        args.add(limit);
        return jdbc.query("""
                SELECT config_key, setting_key, previous_value, updated_value, actor, occurred_at
                FROM cluster.fact_config_audit
                WHERE %s
                ORDER BY occurred_at DESC, config_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> ManagementActivityItemDto.of(
                "config-" + rs.getLong("config_key"),
                "CONFIG_CHANGED",
                "CONFIG",
                Rates.iso(Rates.instant(rs, "occurred_at")),
                false,
                rs.getString("actor"),
                null, null, null, null, null, rs.getString("setting_key"), null,
                rs.getString("previous_value"),
                rs.getString("updated_value")).with(
                null, null, null, null, null, null, null, "ALGORITHM", "CONFIG", null), args.toArray());
    }

    public ManagementActivitySummaryDto summary(Instant from, Instant to) {
        return new ActivityReports(jdbc).summary(from, to);
    }

    public ManagementActivityVolumeDto volume(String metric, String range) {
        return new ActivityReports(jdbc).volume(metric, range);
    }

    public ManagementActivityDetailDto detail(String id) {
        ActivityReports reports = new ActivityReports(jdbc);
        try {
            return reports.detail(id);
        } catch (ResponseStatusException missing) {
            if (missing.getStatusCode() != HttpStatus.NOT_FOUND) {
                throw missing;
            }
            ManagementActivityItemDto item = locate(id);
            if (item == null) {
                throw missing;
            }
            return reports.detailOf(item);
        }
    }

    private ManagementActivityItemDto locate(String id) {
        if (id == null) {
            return null;
        }
        int dash = id.indexOf('-');
        if (dash < 1) {
            return null;
        }
        String prefix = id.substring(0, dash);
        String raw = id.substring(dash + 1);
        if (!raw.chars().allMatch(Character::isDigit)) {
            return null;
        }
        long key = Long.parseLong(raw);
        Instant until = Instant.now().plusSeconds(1);
        return switch (prefix) {
            case "run" -> first(runs(until, 500, Long.toString(key)), id);
            case "change" -> first(changes(until, 500, null, Long.toString(key)), id);
            case "approval" -> first(approvals(until, 500, null), id);
            case "version" -> first(versions(until, 500), id);
            case "alert", "cleared" -> first(alerts(until, 500), id);
            case "evaluation" -> first(evaluations(until, 500, Long.toString(key)), id);
            case "job" -> first(jobs(until, 500), id);
            case "config" -> first(configs(until, 500, null), id);
            default -> null;
        };
    }

    private static ManagementActivityItemDto first(List<ManagementActivityItemDto> items, String id) {
        for (ManagementActivityItemDto item : items) {
            if (id.equals(item.id())) {
                return item;
            }
        }
        return null;
    }

    private static void since(StringBuilder where, List<Object> args, String column) {
        Instant from = FROM.get();
        if (from != null) {
            where.append(" AND ").append(column).append(" >= ?");
            args.add(Rates.ts(from));
        }
    }

    private static String exact(String needle) {
        if (needle == null || needle.length() < 2) {
            return "";
        }
        return needle.substring(1, needle.length() - 1);
    }

    private static String job(java.sql.ResultSet rs) throws java.sql.SQLException {
        long job = rs.getLong("job_key");
        return rs.wasNull() ? null : Long.toString(job);
    }

    private static String severity(String type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "COLLECTION_FAILED", "SOURCE_STOPPED", "JOB_FAILED" -> "ERROR";
            case "PERFORMANCE_ALERT", "ARTICLE_HELD" -> "WARNING";
            default -> null;
        };
    }

    private static boolean matches(
            ManagementActivityItemDto item, String focus, String severity, String service, String source, String algorithm) {
        if (focus != null && !focus.isBlank() && !"ALL".equals(focus)) {
            boolean selected = switch (focus) {
                case "IMPORTANT" -> ActivityPresentation.important(item);
                case "MANUAL" -> !item.automatic();
                case "ERRORS" -> "ERRORS".equals(item.category()) || "ERROR".equals(item.severity());
                case "STORIES" -> item.storyRef() != null;
                case "ARTICLES" -> switch (item.type()) {
                    case "ARTICLES_COLLECTED", "ARTICLE_JOINED", "DUPLICATE_JOINED", "STORY_STARTED", "ARTICLE_HELD",
                            "ARTICLE_APPROVED", "ARTICLE_REJECTED", "ARTICLE_MOVED" -> true;
                    default -> false;
                };
                default -> true;
            };
            if (!selected) {
                return false;
            }
        }
        if (severity != null && !severity.isBlank() && !severity.equals(item.severity())) {
            return false;
        }
        String itemService = item.service() == null ? item.category() : item.service();
        if (service != null && !service.isBlank() && !service.equals(itemService)) {
            return false;
        }
        if (algorithm != null && !algorithm.isBlank()
                && (item.algorithmVersion() == null || !item.algorithmVersion().equals(algorithm))) {
            return false;
        }
        if (source != null && !source.isBlank()) {
            String wanted = source.toLowerCase(Locale.ROOT);
            String name = item.sourceName() == null ? "" : item.sourceName().toLowerCase(Locale.ROOT);
            String code = item.sourceCode() == null ? "" : item.sourceCode().toLowerCase(Locale.ROOT);
            if (!name.contains(wanted) && !code.contains(wanted)) {
                return false;
            }
        }
        return true;
    }

    private static Long first(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String part = raw.split(",")[0].trim();
        return !part.isEmpty() && part.length() < 19 && part.chars().allMatch(Character::isDigit) ? Long.parseLong(part) : null;
    }

    private record Scope(long storyKey, long eventKey) {
    }

    /** The last item of a page: its time and id. Items after it are strictly older, or as old with a smaller id. */
    record Cursor(Instant at, String id) {

        boolean isAfter(ManagementActivityItemDto item) {
            Instant time = Instant.parse(item.at());
            int byTime = time.compareTo(at);
            return byTime < 0 || (byTime == 0 && item.id().compareTo(id) < 0);
        }

        static String encode(ManagementActivityItemDto item) {
            String raw = item.at() + "|" + item.id();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
                int bar = decoded.indexOf('|');
                return new Cursor(Instant.parse(decoded.substring(0, bar)), decoded.substring(bar + 1));
            } catch (RuntimeException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown cursor.");
            }
        }
    }
}
