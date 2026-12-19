package com.newsrater.management;

import com.newsrater.dto.ManagementActivityDetailDto;
import com.newsrater.dto.ManagementActivityFieldDto;
import com.newsrater.dto.ManagementActivityItemDto;
import com.newsrater.dto.ManagementActivitySummaryDto;
import com.newsrater.dto.ManagementActivityTraceDto;
import com.newsrater.dto.ManagementActivityVolumeDto;
import com.newsrater.dto.ManagementActivityVolumePointDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.web.server.ResponseStatusException;

/** Counts, the volume chart, and one event's stored detail. Reads only. */
final class ActivityReports {

    private static final Set<String> METRICS = Set.of(
            "AUTOMATIC", "MANUAL", "ARTICLES", "STORIES", "CORRECTIONS", "ERRORS");
    private static final Set<String> RANGES = Set.of("1h", "24h", "7d", "30d", "all");

    private final JdbcTemplate jdbc;

    ActivityReports(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ManagementActivitySummaryDto summary(Instant from, Instant to) {
        Instant start = from == null ? Instant.now().truncatedTo(ChronoUnit.DAYS) : from;
        Instant end = to == null ? Instant.now() : to;
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end is before the start.");
        }
        long audits = count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE action <> 'BRIEFING' AND NOT (action = 'REVIEW' AND actor <> 'cluster')
                  AND occurred_at >= ? AND occurred_at <= ?
                """, start, end);
        long coverage = count("""
                SELECT COUNT(*) FROM cluster.fact_distribution d
                WHERE d.reason_code <> 'BASELINE' AND d.occurred_at >= ? AND d.occurred_at <= ?
                  AND (
                    NOT EXISTS (
                      SELECT 1 FROM cluster.fact_distribution p
                      WHERE ((d.story_key IS NOT NULL AND p.story_key = d.story_key)
                          OR (d.story_key IS NULL AND p.event_key = d.event_key))
                        AND p.distribution_key < d.distribution_key)
                    OR EXISTS (
                      SELECT 1 FROM cluster.fact_distribution p
                      WHERE p.distribution_key = (
                          SELECT MAX(x.distribution_key) FROM cluster.fact_distribution x
                          WHERE ((d.story_key IS NOT NULL AND x.story_key = d.story_key)
                              OR (d.story_key IS NULL AND x.event_key = d.event_key))
                            AND x.distribution_key < d.distribution_key)
                        AND (p.left_pct <> d.left_pct OR p.center_pct <> d.center_pct OR p.right_pct <> d.right_pct
                          OR p.left_count <> d.left_count OR p.lean_left_count <> d.lean_left_count
                          OR p.center_count <> d.center_count OR p.lean_right_count <> d.lean_right_count
                          OR p.right_count <> d.right_count OR p.untracked_count <> d.untracked_count
                          OR p.tracked_total <> d.tracked_total)))
                """, start, end);
        long changes = count("""
                SELECT COUNT(*) FROM cluster.fact_admin_action
                WHERE occurred_at >= ? AND occurred_at <= ?
                  AND action IN ('EDIT_HEADLINE', 'HIDE_STORY', 'PUBLISH_STORY', 'OUTLET_BIAS', 'SET_LEAN',
                                 'SOURCE_REGISTERED', 'SOURCE_EDITED', 'UNDO')
                """, start, end);
        long runs = count("""
                SELECT COUNT(*) FROM ingest.fact_ingestion_run r
                WHERE r.finished_at IS NOT NULL AND r.finished_at >= ? AND r.finished_at <= ?
                  AND (r.status = 'FAILED' OR EXISTS (SELECT 1 FROM ingest.dim_article a WHERE a.run_key = r.run_key))
                """, start, end);
        long versions = count("""
                SELECT COUNT(*) FROM cluster.dim_algorithm_version WHERE first_seen_at >= ? AND first_seen_at <= ?
                """, start, end);
        long alerts = count("""
                SELECT COUNT(*) FROM cluster.fact_monitor_alert WHERE started_at >= ? AND started_at <= ?
                """, start, end);
        long cleared = count("""
                SELECT COUNT(*) FROM cluster.fact_monitor_alert
                WHERE cleared_at IS NOT NULL AND cleared_at >= ? AND cleared_at <= ?
                """, start, end);
        long evaluations = count("""
                SELECT COUNT(*) FROM cluster.fact_evaluation_label WHERE labeled_at >= ? AND labeled_at <= ?
                """, start, end);
        long failedJobs = count("""
                SELECT COUNT(*) FROM cluster.fact_job_run
                WHERE status = 'FAILED' AND finished_at IS NOT NULL AND finished_at >= ? AND finished_at <= ?
                """, start, end);
        long configs = count("""
                SELECT COUNT(*) FROM cluster.fact_config_audit WHERE occurred_at >= ? AND occurred_at <= ?
                """, start, end);
        long articles = count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE action IN ('CREATE', 'ASSIGN', 'DEDUPE') AND occurred_at >= ? AND occurred_at <= ?
                """, start, end);
        long stories = count("""
                SELECT COUNT(DISTINCT event_key) FROM cluster.fact_audit
                WHERE event_key IS NOT NULL
                  AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'MERGE', 'SPLIT', 'REASSIGN', 'APPROVE', 'REJECT', 'UNPUBLISH', 'PURGE')
                  AND occurred_at >= ? AND occurred_at <= ?
                """, start, end);
        long corrections = count("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE grouping_correction = TRUE AND occurred_at >= ? AND occurred_at <= ?
                """, start, end);
        long errors = count("""
                SELECT COUNT(*) FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED' AND finished_at IS NOT NULL AND finished_at >= ? AND finished_at <= ?
                """, start, end) + failedJobs;
        long events = audits + coverage + changes + runs + versions + alerts + cleared + evaluations + failedJobs + configs;
        return new ManagementActivitySummaryDto(
                Rates.iso(start), Rates.iso(end), events, stories, articles, corrections, errors);
    }

    ManagementActivityVolumeDto volume(String metric, String range) {
        String selected = metric == null || metric.isBlank() ? "AUTOMATIC" : metric;
        String window = range == null || range.isBlank() ? "7d" : range;
        if (!METRICS.contains(selected)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        }
        if (!RANGES.contains(window)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        Instant now = Instant.now();
        Instant earliest = "all".equals(window) ? earliest() : null;
        ActivityVolume.Spec spec = ActivityVolume.spec(window, now, earliest);
        long[] automatic = new long[Math.max(spec.buckets(), 0)];
        long[] manual = new long[automatic.length];
        long[] value = new long[automatic.length];
        long[] grouped = new long[automatic.length];
        if (spec.buckets() > 0) {
            fillAudits(spec, selected, automatic, manual, value);
            fillRuns(spec, selected, automatic, value, grouped);
            fillExtra(spec, selected, value);
        }
        List<ManagementActivityVolumePointDto> points = new ArrayList<>();
        long total = 0;
        for (int i = 0; i < spec.buckets(); i++) {
            long metricValue = "AUTOMATIC".equals(selected) ? automatic[i]
                    : "MANUAL".equals(selected) ? manual[i] : value[i];
            total += metricValue;
            Long groups = "ARTICLES".equals(selected) ? grouped[i] : null;
            points.add(new ManagementActivityVolumePointDto(
                    Rates.iso(spec.start(i)), automatic[i], manual[i], metricValue, groups));
        }
        Long previous = spec.previousFrom() == null ? null : previousTotal(selected, spec.previousFrom(), spec.from());
        return new ManagementActivityVolumeDto(selected, window, spec.bucket(), total, previous, List.copyOf(points));
    }

    ManagementActivityDetailDto detail(String id) {
        if (id == null || id.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown activity.");
        }
        String key = ActivityPresentation.keyOf(id);
        if (key != null) {
            List<ManagementActivityItemDto> events = groupMembers(key);
            if (events.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity was not found.");
            }
            ManagementActivityItemDto item = ActivityPresentation.group(events).stream()
                    .filter(candidate -> id.equals(candidate.id()))
                    .findFirst()
                    .orElse(events.get(0));
            return new ManagementActivityDetailDto(item, events, List.of(), technical(item));
        }
        ManagementActivityItemDto item = one(id);
        if (item == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity was not found.");
        }
        return detailOf(item);
    }

    ManagementActivityDetailDto detailOf(ManagementActivityItemDto item) {
        List<ManagementActivityTraceDto> trace = item.articleId() == null ? List.of() : trace(item.articleId());
        List<ManagementActivityFieldDto> fields = new ArrayList<>(technical(item));
        if (item.id() != null && item.id().startsWith("audit-")) {
            correction(item.id().substring("audit-".length()), fields);
        }
        return new ManagementActivityDetailDto(item, List.of(), trace, List.copyOf(fields));
    }

    private void fillAudits(ActivityVolume.Spec spec, String metric, long[] automatic, long[] manual, long[] value) {
        long step = Math.max(1, spec.stepMillis() / 60_000L);
        jdbc.query("""
                SELECT DATEDIFF('MINUTE', ?, occurred_at) / ? AS bucket,
                       CASE WHEN actor = 'cluster' THEN 1 ELSE 0 END AS automatic
                FROM cluster.fact_audit
                WHERE action <> 'BRIEFING' AND NOT (action = 'REVIEW' AND actor <> 'cluster')
                  AND occurred_at >= ? AND occurred_at < ?
                """, rs -> {
            int bucket = bucket(rs, automatic.length);
            if (bucket < 0) {
                return;
            }
            boolean auto = rs.getInt("automatic") == 1;
            if (auto) {
                automatic[bucket]++;
            } else {
                manual[bucket]++;
            }
            if (("AUTOMATIC".equals(metric) && auto) || ("MANUAL".equals(metric) && !auto)) {
                value[bucket]++;
            }
        }, Rates.ts(spec.from()), step, Rates.ts(spec.from()), Rates.ts(spec.to()));
    }

    private void fillRuns(ActivityVolume.Spec spec, String metric, long[] automatic, long[] value, long[] grouped) {
        long step = Math.max(1, spec.stepMillis() / 60_000L);
        jdbc.query("""
                SELECT DATEDIFF('MINUTE', ?, r.finished_at) / ? AS bucket,
                       (SELECT COUNT(*) FROM ingest.dim_article a WHERE a.run_key = r.run_key) AS articles
                FROM ingest.fact_ingestion_run r
                WHERE r.finished_at IS NOT NULL AND r.finished_at >= ? AND r.finished_at < ?
                  AND (r.status = 'FAILED' OR EXISTS (SELECT 1 FROM ingest.dim_article a WHERE a.run_key = r.run_key))
                """, rs -> {
            int bucket = bucket(rs, automatic.length);
            if (bucket < 0) {
                return;
            }
            automatic[bucket]++;
            grouped[bucket]++;
            if ("ARTICLES".equals(metric)) {
                value[bucket] += rs.getLong("articles");
            } else if ("AUTOMATIC".equals(metric)) {
                value[bucket]++;
            }
        }, Rates.ts(spec.from()), step, Rates.ts(spec.from()), Rates.ts(spec.to()));
    }

    private void fillExtra(ActivityVolume.Spec spec, String metric, long[] value) {
        if (!"STORIES".equals(metric) && !"CORRECTIONS".equals(metric) && !"ERRORS".equals(metric)) {
            return;
        }
        long step = Math.max(1, spec.stepMillis() / 60_000L);
        String sql = switch (metric) {
            case "STORIES" -> """
                    SELECT DATEDIFF('MINUTE', ?, occurred_at) / ? AS bucket, COUNT(DISTINCT event_key) AS amount
                    FROM cluster.fact_audit
                    WHERE event_key IS NOT NULL
                      AND action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'MERGE', 'SPLIT', 'REASSIGN', 'APPROVE', 'REJECT', 'UNPUBLISH', 'PURGE')
                      AND occurred_at >= ? AND occurred_at < ?
                    GROUP BY bucket
                    """;
            case "CORRECTIONS" -> """
                    SELECT DATEDIFF('MINUTE', ?, occurred_at) / ? AS bucket, COUNT(*) AS amount
                    FROM cluster.fact_correction
                    WHERE grouping_correction = TRUE AND occurred_at >= ? AND occurred_at < ?
                    GROUP BY bucket
                    """;
            default -> """
                    SELECT DATEDIFF('MINUTE', ?, finished_at) / ? AS bucket, COUNT(*) AS amount
                    FROM ingest.fact_ingestion_run
                    WHERE status = 'FAILED' AND finished_at IS NOT NULL AND finished_at >= ? AND finished_at < ?
                    GROUP BY bucket
                    """;
        };
        jdbc.query(sql, rs -> {
            int bucket = bucket(rs, value.length);
            if (bucket >= 0) {
                value[bucket] += rs.getLong("amount");
            }
        }, Rates.ts(spec.from()), step, Rates.ts(spec.from()), Rates.ts(spec.to()));
        if ("ERRORS".equals(metric)) {
            jdbc.query("""
                    SELECT DATEDIFF('MINUTE', ?, finished_at) / ? AS bucket, COUNT(*) AS amount
                    FROM cluster.fact_job_run
                    WHERE status = 'FAILED' AND finished_at IS NOT NULL AND finished_at >= ? AND finished_at < ?
                    GROUP BY bucket
                    """, rs -> {
                int bucket = bucket(rs, value.length);
                if (bucket >= 0) {
                    value[bucket] += rs.getLong("amount");
                }
            }, Rates.ts(spec.from()), step, Rates.ts(spec.from()), Rates.ts(spec.to()));
        }
    }

    private Long previousTotal(String metric, Instant from, Instant to) {
        ActivityVolume.Spec spec = new ActivityVolume.Spec(from, to, null, Math.max(1, to.toEpochMilli() - from.toEpochMilli()), 1, "DAY");
        long[] automatic = new long[1];
        long[] manual = new long[1];
        long[] value = new long[1];
        long[] grouped = new long[1];
        if (spec.stepMillis() <= 0) {
            return 0L;
        }
        fillAudits(spec, metric, automatic, manual, value);
        fillRuns(spec, metric, automatic, value, grouped);
        fillExtra(spec, metric, value);
        if ("AUTOMATIC".equals(metric)) {
            return automatic[0];
        }
        if ("MANUAL".equals(metric)) {
            return manual[0];
        }
        return value[0];
    }

    private List<ManagementActivityItemDto> groupMembers(String key) {
        if (key.startsWith("collect:")) {
            String correlation = key.substring("collect:".length());
            return jdbc.query("""
                    SELECT r.run_key, r.finished_at, r.correlation_id,
                           COALESCE(p.name, s.publisher_code, r.source_code) AS source_name, s.publisher_code,
                           (SELECT COUNT(*) FROM ingest.dim_article a WHERE a.run_key = r.run_key) AS new_articles
                    FROM ingest.fact_ingestion_run r
                    LEFT JOIN ingest.dim_source s ON s.source_code = r.source_code AND s.is_current = TRUE
                    LEFT JOIN ingest.dim_publisher p ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                    WHERE r.correlation_id = ? AND r.status <> 'FAILED'
                    ORDER BY r.finished_at DESC, r.run_key DESC
                    """, (rs, row) -> ManagementActivityItemDto.of(
                    "run-" + rs.getLong("run_key"),
                    "ARTICLES_COLLECTED",
                    "COLLECTION",
                    Rates.iso(Rates.instant(rs, "finished_at")),
                    true, null, null, null, null, null, null,
                    rs.getString("source_name"),
                    rs.getLong("new_articles"),
                    null, null).with(
                    null, null, rs.getString("correlation_id"), String.valueOf(rs.getLong("run_key")), null,
                    null, null, "SOURCE", "COLLECTION", rs.getString("publisher_code")), correlation);
        }
        int correlationAt = key.indexOf(":c:");
        int jobAt = key.indexOf(":j:");
        if (!key.startsWith("story:") || (correlationAt < 0 && jobAt < 0)) {
            return List.of();
        }
        int mark = correlationAt >= 0 ? correlationAt : jobAt;
        String ref = key.substring("story:".length(), mark);
        String token = key.substring(mark + 3);
        boolean byCorrelation = correlationAt >= 0;
        Refs.Ref parsed = Refs.parse(ref);
        if (parsed == null) {
            return List.of();
        }
        Long storyKey = "s".equalsIgnoreCase(ref.substring(0, 1)) ? Long.valueOf(ref.substring(1)) : null;
        Long eventKey = storyKey == null ? Long.valueOf(ref.substring(1)) : null;
        List<Object> args = new ArrayList<>();
        String link = byCorrelation ? "a.correlation_id = ?" : "d.run_key = ?";
        args.add(byCorrelation ? token : Long.valueOf(token));
        String scope = storyKey == null ? "a.event_key = ?" : "(e.story_key = ? OR a.event_key = ?)";
        if (storyKey == null) {
            args.add(eventKey);
        } else {
            args.add(storyKey);
            args.add(storyKey);
        }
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
                WHERE a.action IN ('CREATE', 'ASSIGN', 'DEDUPE', 'REVIEW') AND %s AND %s
                ORDER BY a.occurred_at DESC, a.audit_key DESC
                FETCH FIRST 100 ROWS ONLY
                """.formatted(link, scope), (rs, row) -> mapAudit(rs), args.toArray());
    }

    private ManagementActivityItemDto one(String id) {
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
        return switch (prefix) {
            case "audit" -> first(jdbc.query("""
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
                    WHERE a.audit_key = ?
                    """, (rs, row) -> mapAudit(rs), key));
            case "coverage" -> first(jdbc.query("""
                    SELECT d.distribution_key, d.story_key, d.event_key, d.occurred_at, d.correlation_id, d.article_key,
                           d.reason_code, d.left_pct, d.center_pct, d.right_pct, d.left_count, d.lean_left_count,
                           d.center_count, d.lean_right_count, d.right_count, d.untracked_count, d.tracked_total,
                           s.title
                    FROM cluster.fact_distribution d
                    LEFT JOIN PUBLIC.dim_story s ON s.story_key = d.story_key
                    WHERE d.distribution_key = ?
                    """, (rs, row) -> {
                Long storyKey = Rates.nullableLong(rs, "story_key");
                Long eventKey = Rates.nullableLong(rs, "event_key");
                return ManagementActivityItemDto.of(
                        "coverage-" + rs.getLong("distribution_key"),
                        "COVERAGE_UPDATED", "COVERAGE",
                        Rates.iso(Rates.instant(rs, "occurred_at")),
                        true, null,
                        storyKey != null ? Refs.story(storyKey) : eventKey == null ? null : Refs.event(eventKey),
                        storyKey, rs.getString("title"), Rates.nullableLong(rs, "article_key"), null, null, null,
                        null,
                        ActivityCoverage.encode(
                                rs.getInt("left_pct"), rs.getInt("center_pct"), rs.getInt("right_pct"),
                                rs.getInt("left_count"), rs.getInt("lean_left_count"), rs.getInt("center_count"),
                                rs.getInt("lean_right_count"), rs.getInt("right_count"),
                                rs.getInt("untracked_count"), rs.getInt("tracked_total"))).with(
                        null, rs.getString("reason_code"), rs.getString("correlation_id"), null, null,
                        null, null, "STORY", "COVERAGE", null);
            }, key));
            default -> null;
        };
    }

    private static ManagementActivityItemDto mapAudit(ResultSet rs) throws SQLException {
        String actor = rs.getString("actor");
        boolean auto = "cluster".equals(actor);
        String type = ActivityTypes.type(rs.getString("action"), actor);
        Long storyKey = Rates.nullableLong(rs, "story_key");
        Long eventKey = Rates.nullableLong(rs, "event_key");
        long jobKey = rs.getLong("job_key");
        String job = rs.wasNull() ? null : Long.toString(jobKey);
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
                null, null, rs.getString("correlation_id"), job, rs.getString("algorithm_version"),
                null, null, "STORY", ActivityTypes.category(type, auto), rs.getString("publisher_code"));
    }

    private List<ManagementActivityTraceDto> trace(long articleKey) {
        List<ManagementActivityTraceDto> steps = new ArrayList<>();
        jdbc.query("""
                SELECT MIN(first_seen) AS first_seen FROM ingest.bridge_article_source WHERE article_key = ?
                """, rs -> {
            Instant at = Rates.instant(rs, "first_seen");
            if (at != null) {
                steps.add(new ManagementActivityTraceDto("DISCOVERED", Rates.iso(at), null));
            }
        }, articleKey);
        jdbc.query("SELECT inserted_at FROM ingest.dim_article WHERE article_key = ?", rs -> {
            Instant at = Rates.instant(rs, "inserted_at");
            if (at != null) {
                steps.add(new ManagementActivityTraceDto("COLLECTED", Rates.iso(at), null));
            }
        }, articleKey);
        Integer features = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_feature WHERE article_key = ?", Integer.class, articleKey);
        if (features != null && features > 0) {
            steps.add(new ManagementActivityTraceDto("EMBEDDING", null, null));
        }
        Integer membership = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", Integer.class, articleKey);
        if (membership != null && membership > 0) {
            steps.add(new ManagementActivityTraceDto("PROCESSED", null, null));
        }
        jdbc.query("""
                SELECT audit_key, action, actor, occurred_at FROM cluster.fact_audit
                WHERE article_key = ? ORDER BY occurred_at, audit_key
                """, (RowCallbackHandler) rs -> {
            String action = rs.getString("action");
            String code = switch (action == null ? "" : action) {
                case "CREATE", "ASSIGN", "DEDUPE", "REVIEW" -> "GROUPED";
                case "APPROVE", "REJECT", "REASSIGN" -> "REVIEWED";
                case "BRIEFING" -> "PUBLISHED";
                default -> null;
            };
            if (code != null) {
                steps.add(new ManagementActivityTraceDto(
                        code, Rates.iso(Rates.instant(rs, "occurred_at")), "audit-" + rs.getLong("audit_key")));
            }
        }, articleKey);
        jdbc.query("""
                SELECT distribution_key, occurred_at FROM cluster.fact_distribution
                WHERE article_key = ? ORDER BY occurred_at, distribution_key
                """, (RowCallbackHandler) rs -> {
            steps.add(new ManagementActivityTraceDto(
                    "COVERAGE", Rates.iso(Rates.instant(rs, "occurred_at")), "coverage-" + rs.getLong("distribution_key")));
        }, articleKey);
        return List.copyOf(steps);
    }

    private void correction(String auditKey, List<ManagementActivityFieldDto> fields) {
        if (!auditKey.chars().allMatch(Character::isDigit)) {
            return;
        }
        jdbc.query("""
                SELECT original_decision, original_version, prior_state, new_state
                FROM cluster.fact_correction WHERE audit_key = ?
                ORDER BY correction_key DESC FETCH FIRST 1 ROW ONLY
                """, (RowCallbackHandler) rs -> {
            add(fields, "original_decision", rs.getString("original_decision"));
            add(fields, "original_version", rs.getString("original_version"));
            add(fields, "prior_state", rs.getString("prior_state"));
            add(fields, "new_state", rs.getString("new_state"));
        }, Long.parseLong(auditKey));
    }

    private static List<ManagementActivityFieldDto> technical(ManagementActivityItemDto item) {
        List<ManagementActivityFieldDto> fields = new ArrayList<>();
        add(fields, "id", item.id());
        add(fields, "correlation_id", item.correlationId());
        add(fields, "job_id", item.jobId());
        add(fields, "algorithm_version", item.algorithmVersion());
        add(fields, "actor", item.actor());
        add(fields, "entity", item.entityType());
        add(fields, "service", item.service());
        add(fields, "source_code", item.sourceCode());
        add(fields, "reason", item.reason());
        return fields;
    }

    private static void add(List<ManagementActivityFieldDto> fields, String name, String value) {
        if (value != null && !value.isBlank()) {
            fields.add(new ManagementActivityFieldDto(name, value));
        }
    }

    private Instant earliest() {
        return jdbc.query("SELECT MIN(occurred_at) AS first_at FROM cluster.fact_audit", rs -> {
            if (!rs.next()) {
                return null;
            }
            return Rates.instant(rs, "first_at");
        });
    }

    private long count(String sql, Instant from, Instant to) {
        Long count = jdbc.queryForObject(sql, Long.class, Rates.ts(from), Rates.ts(to));
        return count == null ? 0 : count;
    }

    private static int bucket(ResultSet rs, int length) throws SQLException {
        int bucket = rs.getInt("bucket");
        if (rs.wasNull() || bucket < 0 || bucket >= length) {
            return -1;
        }
        return bucket;
    }

    private static <T> T first(List<T> rows) {
        return rows.isEmpty() ? null : rows.get(0);
    }
}
