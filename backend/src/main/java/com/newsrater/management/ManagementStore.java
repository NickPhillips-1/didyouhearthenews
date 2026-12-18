package com.newsrater.management;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.ManagementActivityDto;
import com.newsrater.dto.ManagementArticleDto;
import com.newsrater.dto.ManagementBiasDto;
import com.newsrater.dto.ManagementCandidateDto;
import com.newsrater.dto.ManagementClusterDto;
import com.newsrater.dto.ManagementMemberDto;
import com.newsrater.dto.ManagementQueueItemDto;
import com.newsrater.dto.ManagementSeriesPointDto;
import com.newsrater.dto.ManagementShownStoryDto;
import com.newsrater.dto.ManagementSourceDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

/** Read models for the management page. Queries stay here so the controller never touches JDBC. */
@Component
public class ManagementStore {

    static final BiasDistributionDto EMPTY_BAR = new BiasDistributionDto(0, 0, 0, 0, 0, 0, 0, 0);

    static final String RULE = "Assign when the headline is identical, or the object score is at least 0.8 "
            + "and the action lemma agrees, the place does not conflict, person overlap is not the only link, "
            + "and the time score is at least 0.5. Cosine is the hashing-v1 value and is not the cutoff. "
            + "Semantic similarity is unavailable.";

    private final JdbcTemplate jdbc;

    public ManagementStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    /** Catalog position of each article on a story. A missing outlet is untracked. */
    public Map<String, Long> articleLeanCounts() {
        return jdbc.query("""
                SELECT COALESCE(CAST(o.bias AS VARCHAR(16)), 'UNTRACKED') AS bias, COUNT(*) AS n
                FROM PUBLIC.fact_article a
                LEFT JOIN PUBLIC.dim_outlet o ON o.outlet_key = a.outlet_key
                GROUP BY COALESCE(CAST(o.bias AS VARCHAR(16)), 'UNTRACKED')
                """, rs -> {
            Map<String, Long> counts = new LinkedHashMap<>();
            while (rs.next()) {
                counts.put(rs.getString("bias"), rs.getLong("n"));
            }
            return counts;
        });
    }

    /** Same filter as the reader list: a clustered story with no articles stays hidden. */
    public long storiesShown() {
        return count("""
                SELECT COUNT(*) FROM PUBLIC.dim_story s
                WHERE s.origin <> 'CLUSTERED'
                   OR EXISTS (
                       SELECT 1 FROM PUBLIC.fact_article a WHERE a.story_key = s.story_key)
                """);
    }

    public List<ManagementShownStoryDto> shownStories(int limit) {
        return jdbc.query("""
                SELECT s.story_key, s.title, s.created_at,
                       (SELECT COUNT(*) FROM PUBLIC.fact_article a WHERE a.story_key = s.story_key) AS article_count
                FROM PUBLIC.dim_story s
                WHERE s.origin <> 'CLUSTERED'
                   OR EXISTS (
                       SELECT 1 FROM PUBLIC.fact_article a WHERE a.story_key = s.story_key)
                ORDER BY s.created_at DESC, s.story_key DESC
                LIMIT ?
                """, (rs, row) -> new ManagementShownStoryDto(
                rs.getLong("story_key"),
                rs.getString("title"),
                rs.getLong("article_count"),
                iso(rs, "created_at")), limit);
    }

    public Long averageRunMs() {
        return jdbc.queryForObject("SELECT AVG(elapsed_ms) FROM cluster.fact_run", Long.class);
    }

    public String maxTimestamp(String sql) {
        return jdbc.query(sql, rs -> rs.next() ? iso(rs, 1) : null);
    }

    /** When the clustering pass last started. Bias snapshots are written inside that pass. */
    public Instant latestRun() {
        return jdbc.query("SELECT MAX(started_at) FROM cluster.fact_run", rs -> {
            if (!rs.next()) {
                return null;
            }
            Object value = rs.getObject(1);
            if (value instanceof OffsetDateTime offset) {
                return offset.toInstant();
            }
            if (value instanceof Timestamp timestamp) {
                return timestamp.toInstant();
            }
            return null;
        });
    }

    public List<ManagementClusterDto> clusters(int limit) {
        return jdbc.query("""
                SELECT e.event_key, e.story_key, e.core_headline, e.opened_at,
                       (SELECT MAX(a.occurred_at) FROM cluster.fact_audit a WHERE a.event_key = e.event_key) AS updated_at,
                       (SELECT COUNT(*) FROM cluster.fact_membership m WHERE m.event_key = e.event_key) AS article_count,
                       (SELECT COUNT(DISTINCT f.publisher_code)
                          FROM cluster.fact_membership m
                          JOIN cluster.fact_feature f ON f.article_key = m.article_key
                         WHERE m.event_key = e.event_key) AS publication_count,
                       (SELECT COUNT(*) FROM cluster.fact_membership m
                         WHERE m.event_key = e.event_key AND m.state = 'PENDING') AS pending
                FROM cluster.dim_event e
                ORDER BY e.opened_at DESC
                LIMIT ?
                """, (rs, row) -> cluster(rs), limit);
    }

    public ManagementClusterDto cluster(long eventId) {
        List<ManagementClusterDto> rows = jdbc.query("""
                SELECT e.event_key, e.story_key, e.core_headline, e.opened_at,
                       (SELECT MAX(a.occurred_at) FROM cluster.fact_audit a WHERE a.event_key = e.event_key) AS updated_at,
                       (SELECT COUNT(*) FROM cluster.fact_membership m WHERE m.event_key = e.event_key) AS article_count,
                       (SELECT COUNT(DISTINCT f.publisher_code)
                          FROM cluster.fact_membership m
                          JOIN cluster.fact_feature f ON f.article_key = m.article_key
                         WHERE m.event_key = e.event_key) AS publication_count,
                       (SELECT COUNT(*) FROM cluster.fact_membership m
                         WHERE m.event_key = e.event_key AND m.state = 'PENDING') AS pending
                FROM cluster.dim_event e
                WHERE e.event_key = ?
                """, (rs, row) -> cluster(rs), eventId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public BiasDistributionDto latestBar(long eventId) {
        List<BiasDistributionDto> rows = jdbc.query("""
                SELECT left_count, center_count, right_count, untracked_count, tracked_total,
                       left_pct, center_pct, right_pct
                FROM cluster.fact_distribution
                WHERE event_key = ?
                ORDER BY distribution_key DESC
                LIMIT 1
                """, (rs, row) -> new BiasDistributionDto(
                rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                rs.getInt(6), rs.getInt(7), rs.getInt(8)), eventId);
        return rows.isEmpty() ? EMPTY_BAR : rows.get(0);
    }

    public List<ManagementMemberDto> members(long eventId) {
        return jdbc.query("""
                SELECT m.membership_key, m.article_key, COALESCE(f.headline, ''), COALESCE(p.name, a.publisher_code),
                       f.published_at, m.state, m.veto, m.object_score, m.cosine, m.entity_score, m.time_score,
                       m.lemma_score, m.place_score, m.duplicate_of
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key
                LEFT JOIN ingest.dim_publisher p
                  ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.event_key = ?
                ORDER BY f.published_at NULLS LAST, m.article_key
                """, (rs, row) -> new ManagementMemberDto(
                rs.getLong(1),
                rs.getLong(2),
                rs.getString(3),
                rs.getString(4),
                iso(rs, 5),
                rs.getString(6),
                rs.getString(7),
                rs.getDouble(8),
                rs.getDouble(9),
                rs.getDouble(10),
                rs.getDouble(11),
                rs.getDouble(12),
                rs.getDouble(13),
                rs.getObject(14) != null), eventId);
    }

    public List<ManagementCandidateDto> traces(long articleId) {
        return jdbc.query("""
                SELECT event_key, rank_no, chosen, object_score, cosine, entity_score, time_score,
                       lemma_score, place_score, content_overlap, identical, assign_match, hold_match,
                       veto, duplicate_match, elapsed_ms
                FROM cluster.fact_trace
                WHERE article_key = ?
                ORDER BY rank_no
                """, (rs, row) -> new ManagementCandidateDto(
                nullableLong(rs, 1),
                rs.getInt(2),
                rs.getBoolean(3),
                rs.getDouble(4),
                rs.getDouble(5),
                rs.getDouble(6),
                rs.getDouble(7),
                rs.getDouble(8),
                rs.getDouble(9),
                rs.getInt(10),
                rs.getBoolean(11),
                rs.getBoolean(12),
                rs.getBoolean(13),
                rs.getString(14),
                rs.getBoolean(15),
                nullableLong(rs, 16)), articleId);
    }

    public List<ManagementBiasDto> biasPage(int limit) {
        return jdbc.query("""
                SELECT d.event_key, d.story_key, COALESCE(e.core_headline, ''),
                       d.left_count, d.lean_left_count, d.center_count, d.lean_right_count, d.right_count,
                       d.untracked_count, d.tracked_total, d.left_pct, d.center_pct, d.right_pct,
                       d.occurred_at, d.reason_code, d.outlet_bias, d.distribution_key
                FROM cluster.fact_distribution d
                LEFT JOIN cluster.dim_event e ON e.event_key = d.event_key
                WHERE d.distribution_key IN (
                    SELECT MAX(distribution_key) FROM cluster.fact_distribution GROUP BY event_key
                )
                ORDER BY d.occurred_at DESC
                LIMIT ?
                """, (rs, row) -> biasRow(rs), limit);
    }

    public ManagementBiasDto bias(long eventId) {
        List<ManagementBiasDto> rows = jdbc.query("""
                SELECT d.event_key, d.story_key, COALESCE(e.core_headline, ''),
                       d.left_count, d.lean_left_count, d.center_count, d.lean_right_count, d.right_count,
                       d.untracked_count, d.tracked_total, d.left_pct, d.center_pct, d.right_pct,
                       d.occurred_at, d.reason_code, d.outlet_bias, d.distribution_key
                FROM cluster.fact_distribution d
                LEFT JOIN cluster.dim_event e ON e.event_key = d.event_key
                WHERE d.event_key = ?
                ORDER BY d.distribution_key DESC
                LIMIT 1
                """, (rs, row) -> biasRow(rs), eventId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public String previousSummary(long eventId, long exceptDistributionKey) {
        List<String> rows = jdbc.query("""
                SELECT left_pct, center_pct, right_pct, reason_code, outlet_bias
                FROM cluster.fact_distribution
                WHERE event_key = ? AND distribution_key < ?
                ORDER BY distribution_key DESC
                LIMIT 1
                """, (rs, row) -> "L " + rs.getInt(1) + "% | C " + rs.getInt(2) + "% | R " + rs.getInt(3) + "%. "
                + reasonSentence(rs.getString(4), rs.getString(5)), eventId, exceptDistributionKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public long latestDistributionKey(long eventId) {
        Long key = jdbc.queryForObject("""
                SELECT MAX(distribution_key) FROM cluster.fact_distribution WHERE event_key = ?
                """, Long.class, eventId);
        return key == null ? 0L : key;
    }

    public List<ManagementSourceDto> sources() {
        return jdbc.query("""
                SELECT s.source_code, p.name, s.approved, s.enabled,
                       (SELECT LISTAGG(d.domain, ', ') FROM ingest.dim_publisher_domain d
                         WHERE d.publisher_code = s.publisher_code) AS domains
                FROM ingest.dim_source s
                JOIN ingest.dim_publisher p
                  ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                WHERE s.is_current = TRUE
                ORDER BY p.name, s.source_code
                """, (rs, row) -> new ManagementSourceDto(
                rs.getString(1),
                rs.getString(2),
                rs.getBoolean(3),
                rs.getBoolean(4),
                rs.getString(5),
                null,
                null));
    }

    public String catalogBias(String domain) {
        if (domain == null || domain.isBlank()) {
            return null;
        }
        List<String> rows = jdbc.queryForList(
                "SELECT bias FROM PUBLIC.dim_outlet WHERE LOWER(domain) = LOWER(?)", String.class, domain.trim());
        return rows.isEmpty() ? null : rows.get(0);
    }

    public String proposalBias(String domain) {
        if (domain == null || domain.isBlank()) {
            return null;
        }
        List<String> rows = jdbc.query("""
                SELECT pr.proposed_bias
                FROM lean.proposal pr
                JOIN lean.sample sa ON sa.sample_key = pr.sample_key
                WHERE LOWER(sa.domain) = LOWER(?) AND pr.abstain = FALSE AND pr.proposed_bias IS NOT NULL
                ORDER BY pr.proposal_key DESC
                LIMIT 1
                """, (rs, row) -> rs.getString(1), domain.trim());
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<ManagementQueueItemDto> pending(String kind) {
        String veto = "veto".equals(kind) ? "AND m.veto IS NOT NULL" : "";
        return jdbc.query("""
                SELECT m.membership_key, m.event_key, m.article_key, e.story_key,
                       COALESCE(f.headline, ''), COALESCE(m.veto, ''), COALESCE(p.name, a.publisher_code)
                FROM cluster.fact_membership m
                LEFT JOIN cluster.dim_event e ON e.event_key = m.event_key
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key
                LEFT JOIN ingest.dim_publisher p
                  ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.state = 'PENDING' %s
                ORDER BY m.membership_key DESC
                LIMIT 50
                """.formatted(veto), (rs, row) -> new ManagementQueueItemDto(
                "veto".equals(kind) ? "veto" : "pending",
                rs.getString(5),
                rs.getString(6),
                rs.getLong(1),
                nullableLong(rs, 2),
                rs.getLong(3),
                nullableLong(rs, 4),
                null));
    }

    public List<ManagementQueueItemDto> duplicates() {
        return jdbc.query("""
                SELECT m.membership_key, m.event_key, m.article_key, e.story_key, COALESCE(f.headline, ''),
                       m.duplicate_of
                FROM cluster.fact_membership m
                LEFT JOIN cluster.dim_event e ON e.event_key = m.event_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key
                WHERE m.duplicate_of IS NOT NULL
                ORDER BY m.membership_key DESC
                LIMIT 50
                """, (rs, row) -> new ManagementQueueItemDto(
                "duplicate",
                rs.getString(5),
                "Duplicate of article " + rs.getLong(6),
                rs.getLong(1),
                nullableLong(rs, 2),
                rs.getLong(3),
                nullableLong(rs, 4),
                null));
    }

    public List<ManagementQueueItemDto> unapprovedSources() {
        return jdbc.query("""
                SELECT s.source_code, p.name
                FROM ingest.dim_source s
                JOIN ingest.dim_publisher p
                  ON p.publisher_code = s.publisher_code AND p.is_current = TRUE
                WHERE s.is_current = TRUE AND s.approved = FALSE
                ORDER BY p.name
                """, (rs, row) -> new ManagementQueueItemDto(
                "unapproved",
                rs.getString(2),
                "Approval is set in the source list. This page does not change it.",
                null, null, null, null, rs.getString(1)));
    }

    public List<ManagementQueueItemDto> conflicts() {
        return jdbc.query("""
                SELECT sa.domain, o.bias, pr.proposed_bias
                FROM lean.proposal pr
                JOIN lean.sample sa ON sa.sample_key = pr.sample_key
                JOIN PUBLIC.dim_outlet o ON LOWER(o.domain) = LOWER(sa.domain)
                WHERE pr.abstain = FALSE AND pr.proposed_bias IS NOT NULL AND pr.proposed_bias <> o.bias
                ORDER BY sa.domain
                LIMIT 50
                """, (rs, row) -> new ManagementQueueItemDto(
                "conflict",
                rs.getString(1),
                "Catalog " + rs.getString(2) + ", proposal " + rs.getString(3) + ". A proposal is not a measurement.",
                null, null, null, null, rs.getString(1)));
    }

    public List<ManagementQueueItemDto> failedRuns() {
        return jdbc.query("""
                SELECT run_key, source_code, finished_at
                FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED'
                ORDER BY run_key DESC
                LIMIT 50
                """, (rs, row) -> new ManagementQueueItemDto(
                "failed",
                rs.getString(2),
                "Ingest run " + rs.getLong(1) + " failed.",
                null, null, null, null, rs.getString(2)));
    }

    public List<ManagementActivityDto> activity(Long before, String action, String query, int limit) {
        String like = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase() + "%";
        return jdbc.query("""
                SELECT a.audit_key, a.action, COALESCE(f.headline, a.detail, ''), a.occurred_at,
                       a.event_key, a.article_key, a.actor
                FROM cluster.fact_audit a
                LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key
                WHERE (? IS NULL OR a.audit_key < ?)
                  AND (? IS NULL OR a.action = ?)
                  AND (? IS NULL OR LOWER(COALESCE(f.headline, a.detail, '')) LIKE ?)
                ORDER BY a.audit_key DESC
                LIMIT ?
                """, (rs, row) -> new ManagementActivityDto(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                iso(rs, 4),
                nullableLong(rs, 5),
                nullableLong(rs, 6),
                rs.getString(7)),
                before, before, action, action, like, like, limit);
    }

    public List<ManagementActivityDto> activityAfter(long auditKey, int limit) {
        return jdbc.query("""
                SELECT a.audit_key, a.action, COALESCE(f.headline, a.detail, ''), a.occurred_at,
                       a.event_key, a.article_key, a.actor
                FROM cluster.fact_audit a
                LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key
                WHERE a.audit_key > ?
                ORDER BY a.audit_key
                LIMIT ?
                """, (rs, row) -> new ManagementActivityDto(
                rs.getLong(1), rs.getString(2), rs.getString(3), iso(rs, 4),
                nullableLong(rs, 5), nullableLong(rs, 6), rs.getString(7)), auditKey, limit);
    }

    public List<ManagementSeriesPointDto> runsSince(Instant from, Instant to) {
        return buckets("""
                SELECT FORMATDATETIME(started_at, 'yyyy-MM-dd HH:00') AS bucket, COUNT(*)
                FROM cluster.fact_run
                WHERE started_at >= ? AND started_at < ?
                GROUP BY bucket
                ORDER BY bucket
                """, from, to);
    }

    public List<ManagementSeriesPointDto> failuresSince(Instant from, Instant to) {
        return buckets("""
                SELECT FORMATDATETIME(finished_at, 'yyyy-MM-dd HH:00') AS bucket, COUNT(*)
                FROM ingest.fact_ingestion_run
                WHERE status = 'FAILED' AND finished_at >= ? AND finished_at < ?
                GROUP BY bucket
                ORDER BY bucket
                """, from, to);
    }

    public Double averageCosine(Instant from, Instant to) {
        return jdbc.queryForObject("""
                SELECT AVG(m.cosine)
                FROM cluster.fact_membership m
                JOIN cluster.fact_audit a ON a.article_key = m.article_key AND a.action IN ('ASSIGN', 'DEDUPE')
                WHERE a.occurred_at >= ? AND a.occurred_at < ?
                """, Double.class, timestamp(from), timestamp(to));
    }

    public long auditCount(String action, Instant from, Instant to) {
        return count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE action = ? AND occurred_at >= ? AND occurred_at < ?
                """, action, timestamp(from), timestamp(to));
    }

    public long auditCountIn(Instant from, Instant to, String... actions) {
        if (actions.length == 0) {
            return 0;
        }
        String marks = "?,".repeat(actions.length);
        marks = marks.substring(0, marks.length() - 1);
        Object[] args = new Object[actions.length + 2];
        System.arraycopy(actions, 0, args, 0, actions.length);
        args[actions.length] = timestamp(from);
        args[actions.length + 1] = timestamp(to);
        return count("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE action IN (%s) AND occurred_at >= ? AND occurred_at < ?
                """.formatted(marks), args);
    }

    public long insertAdminAction(
            String administrator,
            String action,
            String previous,
            String updated,
            String reason,
            String articleKeys,
            String storyKeys,
            String eventKeys,
            boolean reversible) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT INTO cluster.fact_admin_action (
                        administrator, action, occurred_at, previous_value, updated_value, reason,
                        article_keys, story_keys, event_keys, reversible)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, new String[] {"action_key"});
            ps.setString(1, administrator);
            ps.setString(2, action);
            ps.setObject(3, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            ps.setString(4, previous);
            ps.setString(5, updated);
            ps.setString(6, reason);
            ps.setString(7, articleKeys);
            ps.setString(8, storyKeys);
            ps.setString(9, eventKeys);
            ps.setBoolean(10, reversible);
            return ps;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }

    public AdminAction loadAction(long actionKey) {
        List<AdminAction> rows = jdbc.query("""
                SELECT action_key, administrator, action, previous_value, updated_value, reason,
                       article_keys, story_keys, event_keys, reversible, reversed_at
                FROM cluster.fact_admin_action
                WHERE action_key = ?
                """, (rs, row) -> new AdminAction(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getString(8),
                rs.getString(9),
                rs.getBoolean(10),
                rs.getObject(11) != null), actionKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void markReversed(long actionKey) {
        jdbc.update(
                "UPDATE cluster.fact_admin_action SET reversed_at = ? WHERE action_key = ?",
                OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC),
                actionKey);
    }

    public String membershipState(long membershipId) {
        List<String> rows = jdbc.queryForList(
                "SELECT state FROM cluster.fact_membership WHERE membership_key = ?", String.class, membershipId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Long membershipEvent(long membershipId) {
        List<Long> rows = jdbc.query(
                "SELECT event_key FROM cluster.fact_membership WHERE membership_key = ?",
                (rs, row) -> nullableLong(rs, 1), membershipId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public static String reasonSentence(String reason, String outletBias) {
        String lean = outletBias == null ? null : outletBias.replace('_', ' ').toLowerCase();
        if (lean != null && ("ASSIGN".equals(reason) || "PUBLISH".equals(reason) || "APPROVE".equals(reason))) {
            return "New " + lean + " publication added.";
        }
        if ("REJECT".equals(reason)) {
            return "An article was removed from the story.";
        }
        if ("REASSIGN".equals(reason)) {
            return lean == null ? "An article moved to another story." : "An article rated " + lean + " moved.";
        }
        if ("MERGE".equals(reason)) {
            return "Two clusters were merged.";
        }
        if ("SPLIT".equals(reason)) {
            return "A cluster was split.";
        }
        if ("CATALOG".equals(reason)) {
            return lean == null ? "A catalog lean was corrected." : "Catalog lean set to " + lean + ".";
        }
        if ("RECALCULATE".equals(reason)) {
            return "The distribution was calculated again from the stored articles.";
        }
        return reason == null ? "Distribution updated." : reason;
    }

    private int publicationCount(long eventId) {
        return (int) count("""
                SELECT COUNT(DISTINCT f.publisher_code)
                FROM cluster.fact_membership m
                JOIN cluster.fact_feature f ON f.article_key = m.article_key
                WHERE m.event_key = ?
                """, eventId);
    }

    private List<ManagementSeriesPointDto> buckets(String sql, Instant from, Instant to) {
        return jdbc.query(sql, (rs, row) -> new ManagementSeriesPointDto(rs.getString(1), rs.getLong(2)),
                timestamp(from), timestamp(to));
    }

    private ManagementClusterDto cluster(ResultSet rs) throws SQLException {
        long eventId = rs.getLong("event_key");
        return new ManagementClusterDto(
                eventId,
                nullableLong(rs, "story_key"),
                rs.getString("core_headline"),
                rs.getInt("article_count"),
                rs.getInt("publication_count"),
                iso(rs, "opened_at"),
                iso(rs, "updated_at"),
                latestBar(eventId),
                rs.getInt("pending"));
    }

    private ManagementBiasDto biasRow(ResultSet rs) throws SQLException {
        long eventId = rs.getLong(1);
        long distributionKey = rs.getLong(17);
        BiasDistributionDto bar = new BiasDistributionDto(
                rs.getInt(4) + rs.getInt(5),
                rs.getInt(6),
                rs.getInt(7) + rs.getInt(8),
                rs.getInt(9),
                rs.getInt(10),
                rs.getInt(11),
                rs.getInt(12),
                rs.getInt(13));
        int articles = rs.getInt(4) + rs.getInt(5) + rs.getInt(6) + rs.getInt(7) + rs.getInt(8) + rs.getInt(9);
        return new ManagementBiasDto(
                eventId,
                nullableLong(rs, 2),
                rs.getString(3),
                articles,
                publicationCount(eventId),
                rs.getInt(4),
                rs.getInt(5),
                rs.getInt(6),
                rs.getInt(7),
                rs.getInt(8),
                rs.getInt(9),
                bar,
                rs.getInt(10),
                iso(rs, 14),
                "Calculated",
                reasonSentence(rs.getString(15), rs.getString(16)),
                previousSummary(eventId, distributionKey));
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private static String iso(ResultSet rs, String column) throws SQLException {
        return isoValue(rs.getObject(column));
    }

    private static String iso(ResultSet rs, int column) throws SQLException {
        return isoValue(rs.getObject(column));
    }

    private static String isoValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant().toString();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        return value.toString();
    }

    private static Long nullableLong(ResultSet rs, int column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    public ManagementArticleDto article(long articleId) {
        List<ManagementArticleDto> rows = jdbc.query("""
                SELECT m.article_key, COALESCE(f.headline, ''), COALESCE(p.name, a.publisher_code, ''),
                       f.published_at, m.event_key, COALESCE(e.core_headline, ''), m.state, m.veto
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key
                LEFT JOIN cluster.dim_event e ON e.event_key = m.event_key
                LEFT JOIN ingest.dim_publisher p
                  ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.article_key = ?
                """, (rs, row) -> {
            List<ManagementCandidateDto> candidates = traces(articleId);
            Long elapsed = candidates.stream()
                    .filter(candidate -> candidate.rank() == 0)
                    .map(ManagementCandidateDto::elapsedMs)
                    .findFirst()
                    .orElse(null);
            String decided = jdbc.query("""
                    SELECT occurred_at FROM cluster.fact_audit
                    WHERE article_key = ? AND action IN ('ASSIGN', 'CREATE', 'REVIEW', 'DEDUPE')
                    ORDER BY audit_key DESC LIMIT 1
                    """, (audit, n) -> iso(audit, 1), articleId).stream().findFirst().orElse(null);
            return new ManagementArticleDto(
                    rs.getLong(1),
                    rs.getString(2),
                    rs.getString(3),
                    iso(rs, 4),
                    nullableLong(rs, 5),
                    rs.getString(6),
                    rs.getString(7),
                    decided,
                    RULE + (rs.getString(8) == null ? "" : " Veto: " + rs.getString(8) + "."),
                    elapsed,
                    candidates,
                    !candidates.isEmpty());
        }, articleId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public record AdminAction(
            long actionKey,
            String administrator,
            String action,
            String previous,
            String updated,
            String reason,
            String articleKeys,
            String storyKeys,
            String eventKeys,
            boolean reversible,
            boolean reversed
    ) {
    }
}
