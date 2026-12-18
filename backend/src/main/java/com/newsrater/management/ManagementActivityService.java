package com.newsrater.management;

import com.newsrater.dto.ManagementActivityFeedDto;
import com.newsrater.dto.ManagementActivityItemDto;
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
            "COLLECTION", "GROUPING", "PUBLISHING", "COVERAGE", "CORRECTIONS", "SOURCES", "ALGORITHM", "ERRORS");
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
        if (category != null && !category.isBlank() && !CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown category.");
        }
        int pageSize = size <= 0 ? 50 : Math.min(size, 100);
        Cursor cursor = Cursor.decode(before);
        Instant until = cursor == null ? Instant.now().plusSeconds(1) : cursor.at();
        Scope scope = scope(storyRef);
        String needle = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        int limit = pageSize + 20;
        String wanted = category == null || category.isBlank() ? null : category;

        List<ManagementActivityItemDto> items = new ArrayList<>();
        if (wants(wanted, "GROUPING", "PUBLISHING", "CORRECTIONS")) {
            items.addAll(audits(until, limit, scope, needle, automatic));
        }
        if (wants(wanted, "COVERAGE")) {
            items.addAll(coverage(until, limit, scope, automatic));
        }
        if (wants(wanted, "CORRECTIONS", "SOURCES") && !Boolean.TRUE.equals(automatic)) {
            items.addAll(changes(until, limit, scope, needle));
        }
        if (scope == null && !Boolean.FALSE.equals(automatic)) {
            if (wants(wanted, "COLLECTION", "ERRORS")) {
                items.addAll(runs(until, limit, needle));
            }
            if (wants(wanted, "SOURCES")) {
                items.addAll(approvals(until, limit, needle));
            }
            if (wants(wanted, "ALGORITHM")) {
                items.addAll(versions(until, limit));
                items.addAll(alerts(until, limit));
            }
        }
        List<ManagementActivityItemDto> ordered = items.stream()
                .filter(item -> item.type() != null && item.category() != null)
                .filter(item -> wanted == null || wanted.equals(item.category()))
                .filter(item -> cursor == null || cursor.isAfter(item))
                .sorted(NEWEST)
                .toList();
        List<ManagementActivityItemDto> page = ordered.size() > pageSize ? ordered.subList(0, pageSize) : ordered;
        String next = ordered.size() > pageSize ? Cursor.encode(page.get(page.size() - 1)) : null;
        return new ManagementActivityFeedDto(List.copyOf(page), next);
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
                          OR LOWER(COALESCE(p.name, d.publisher_code, '')) LIKE ?)
                    """);
            args.add(needle);
            args.add(needle);
            args.add(needle);
        }
        args.add(limit);
        return jdbc.query("""
                SELECT a.audit_key, a.action, a.actor, a.event_key, a.article_key, a.occurred_at, a.prior_state,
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
            return new ManagementActivityItemDto(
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
                    null);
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
        args.add(limit);
        return jdbc.query("""
                SELECT d.distribution_key, d.story_key, d.event_key, d.reason_code, d.occurred_at,
                       d.left_pct, d.center_pct, d.right_pct, s.title,
                       (SELECT CAST(x.left_pct AS VARCHAR(4)) || '/' || CAST(x.center_pct AS VARCHAR(4)) || '/'
                               || CAST(x.right_pct AS VARCHAR(4))
                          FROM cluster.fact_distribution x
                         WHERE x.story_key = d.story_key AND x.distribution_key < d.distribution_key
                         ORDER BY x.distribution_key DESC FETCH FIRST 1 ROW ONLY) AS previous_value
                FROM cluster.fact_distribution d
                LEFT JOIN PUBLIC.dim_story s ON s.story_key = d.story_key
                WHERE %s
                ORDER BY d.occurred_at DESC, d.distribution_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(where), (rs, row) -> {
            boolean auto = !List.of("CATALOG", "RECALCULATE").contains(rs.getString("reason_code"));
            Long storyKey = Rates.nullableLong(rs, "story_key");
            Long eventKey = Rates.nullableLong(rs, "event_key");
            return new ManagementActivityItemDto(
                    "coverage-" + rs.getLong("distribution_key"),
                    "COVERAGE_UPDATED",
                    "COVERAGE",
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    auto,
                    null,
                    storyKey != null ? Refs.story(storyKey) : eventKey == null ? null : Refs.event(eventKey),
                    storyKey,
                    rs.getString("title"),
                    null,
                    null,
                    null,
                    null,
                    rs.getString("previous_value"),
                    rs.getInt("left_pct") + "/" + rs.getInt("center_pct") + "/" + rs.getInt("right_pct"));
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> changes(Instant until, int limit, Scope scope, String needle) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("""
                c.occurred_at <= ?
                AND (c.action IN ('EDIT_HEADLINE', 'HIDE_STORY', 'PUBLISH_STORY', 'OUTLET_BIAS', 'SET_LEAN')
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
            where.append(" AND (LOWER(COALESCE(c.updated_value, '')) LIKE ? OR LOWER(COALESCE(c.previous_value, '')) LIKE ?)");
            args.add(needle);
            args.add(needle);
        }
        args.add(limit);
        return jdbc.query("""
                SELECT c.action_key, c.administrator, c.action, c.occurred_at, c.previous_value, c.updated_value,
                       c.story_keys, c.event_keys, u.action AS undone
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
                case "UNDO" -> "HIDE_STORY".equals(undone) ? "STORY_SHOWN"
                        : "PUBLISH_STORY".equals(undone) ? "STORY_HIDDEN" : "HEADLINE_EDITED";
                default -> null;
            };
            Long storyKey = first(rs.getString("story_keys"));
            Long eventKey = first(rs.getString("event_keys"));
            boolean lean = "LEAN_CHANGED".equals(type);
            ManagementIndex.Entry entry = storyKey != null ? index.snapshot().byStory(storyKey)
                    : index.snapshot().byEvent(eventKey);
            return new ManagementActivityItemDto(
                    "change-" + rs.getLong("action_key"),
                    type,
                    ActivityTypes.category(type, false),
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    false,
                    rs.getString("administrator"),
                    lean ? null : entry != null ? entry.ref() : storyKey != null ? Refs.story(storyKey)
                            : eventKey == null ? null : Refs.event(eventKey),
                    lean ? null : storyKey,
                    lean || entry == null ? null : entry.headline(),
                    null,
                    null,
                    lean ? rs.getString("event_keys") : null,
                    null,
                    rs.getString("previous_value"),
                    rs.getString("updated_value"));
        }, args.toArray());
    }

    private List<ManagementActivityItemDto> runs(Instant until, int limit, String needle) {
        List<Object> args = new ArrayList<>();
        args.add(Rates.ts(until));
        String filter = "";
        if (needle != null) {
            filter = " AND (LOWER(COALESCE(p.name, '')) LIKE ? OR LOWER(r.source_code) LIKE ?)";
            args.add(needle);
            args.add(needle);
        }
        args.add(limit);
        return jdbc.query("""
                SELECT r.run_key, r.source_code, r.status, r.finished_at, r.failure_code,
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
            return new ManagementActivityItemDto(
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
                    failed ? rs.getString("failure_code") : null);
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
        args.add(limit);
        return jdbc.query("""
                SELECT s.source_key, s.valid_from, s.approved, s.enabled, earlier.approved AS was_approved,
                       COALESCE(p.name, s.publisher_code) AS source_name
                FROM ingest.dim_source s
                JOIN ingest.dim_source earlier
                  ON earlier.source_code = s.source_code AND earlier.valid_to = s.valid_from
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                WHERE (earlier.approved <> s.approved OR earlier.enabled <> s.enabled) AND s.valid_from <= ? %s
                ORDER BY s.valid_from DESC, s.source_key DESC
                FETCH FIRST ? ROWS ONLY
                """.formatted(filter), (rs, row) -> new ManagementActivityItemDto(
                "approval-" + rs.getLong("source_key"),
                "SOURCE_APPROVAL_CHANGED",
                "SOURCES",
                Rates.iso(Rates.instant(rs, "valid_from")),
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                rs.getString("source_name"),
                null,
                rs.getBoolean("was_approved") ? "APPROVED" : "WAITING",
                rs.getBoolean("approved") ? "APPROVED" : "WAITING"), args.toArray());
    }

    private List<ManagementActivityItemDto> versions(Instant until, int limit) {
        return jdbc.query("""
                SELECT v.version_key, v.version_id, v.first_seen_at,
                       (SELECT w.version_id FROM cluster.dim_algorithm_version w
                         WHERE w.first_seen_at < v.first_seen_at
                         ORDER BY w.first_seen_at DESC FETCH FIRST 1 ROW ONLY) AS previous_id
                FROM cluster.dim_algorithm_version v
                WHERE v.first_seen_at <= ?
                ORDER BY v.first_seen_at DESC
                FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> new ManagementActivityItemDto(
                "version-" + rs.getLong("version_key"),
                "ALGORITHM_CHANGED",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "first_seen_at")),
                true,
                null, null, null, null, null, null, null, null,
                rs.getString("previous_id"),
                rs.getString("version_id")), Rates.ts(until), limit);
    }

    private List<ManagementActivityItemDto> alerts(Instant until, int limit) {
        List<ManagementActivityItemDto> items = new ArrayList<>(jdbc.query("""
                SELECT alert_key, metric_code, status, started_at FROM cluster.fact_monitor_alert
                WHERE started_at <= ?
                ORDER BY started_at DESC FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> new ManagementActivityItemDto(
                "alert-" + rs.getLong("alert_key"),
                "PERFORMANCE_ALERT",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "started_at")),
                true,
                null, null, null, null, null, null, null, null,
                rs.getString("status"),
                rs.getString("metric_code")), Rates.ts(until), limit));
        items.addAll(jdbc.query("""
                SELECT alert_key, metric_code, cleared_at FROM cluster.fact_monitor_alert
                WHERE cleared_at IS NOT NULL AND cleared_at <= ?
                ORDER BY cleared_at DESC FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> new ManagementActivityItemDto(
                "cleared-" + rs.getLong("alert_key"),
                "PERFORMANCE_ALERT_CLEARED",
                "ALGORITHM",
                Rates.iso(Rates.instant(rs, "cleared_at")),
                true,
                null, null, null, null, null, null, null, null,
                null,
                rs.getString("metric_code")), Rates.ts(until), limit));
        return items;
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
