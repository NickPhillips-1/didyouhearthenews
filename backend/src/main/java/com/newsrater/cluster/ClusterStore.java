package com.newsrater.cluster;

import com.newsrater.service.ArticleFetchService;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;

/** JDBC for schema {@code cluster}. Hibernate does not map these tables. */
@Component
public class ClusterStore {

    /** Retrieval tokens sent to the posting lookup for one headline. */
    static final int MAX_RETRIEVAL_TOKENS = 80;

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final AlgorithmVersion version;

    public ClusterStore(JdbcTemplate jdbc, ApplicationEventPublisher events, AlgorithmVersion version) {
        this.jdbc = jdbc;
        this.events = events;
        this.version = version;
    }

    public List<Incoming> unlabeled() {
        return jdbc.query("""
                SELECT a.article_key, a.canonical_url, a.publisher_code, f.headline, f.published_at, f.updated_at
                FROM ingest.fact_article f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                WHERE NOT EXISTS (
                    SELECT 1 FROM cluster.fact_membership m WHERE m.article_key = a.article_key
                )
                ORDER BY f.published_at NULLS LAST, a.article_key
                """, (rs, row) -> new Incoming(
                rs.getLong("article_key"),
                rs.getString("canonical_url"),
                rs.getString("publisher_code"),
                rs.getString("headline"),
                instant(rs, "published_at"),
                instant(rs, "updated_at")));
    }

    /** URLs already stored on a briefing. Manual paste is not reclustered. */
    public Set<String> publicUrls() {
        return Set.copyOf(new LinkedHashSet<>(jdbc.queryForList(
                "SELECT url FROM PUBLIC.fact_article WHERE url IS NOT NULL", String.class)));
    }

    /**
     * Grouping corrections recorded since {@code since}: an administrator overrode an automatic
     * grouping decision. Approving or rejecting a held article is a review answer and is not counted.
     */
    public int correctionsSince(Instant since) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE grouping_correction = TRUE
                  AND reversed_at IS NULL
                  AND occurred_at >= ?
                """, Integer.class, ts(since));
        return count == null ? 0 : count;
    }

    public int automaticDecisionsSince(Instant since) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_audit
                WHERE action IN ('ASSIGN', 'CREATE')
                  AND actor = 'cluster'
                  AND occurred_at >= ?
                """, Integer.class, ts(since));
        return count == null ? 0 : count;
    }

    /** {@code reviewed} then {@code articles_seen}, summed over runs in the window. */
    public long[] reviewTotals(Instant since) {
        long[] totals = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CAST(reviewed AS BIGINT)), 0),
                       COALESCE(SUM(CAST(articles_seen AS BIGINT)), 0)
                FROM cluster.fact_run
                WHERE started_at >= ?
                """, (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, ts(since));
        return totals == null ? new long[] {0, 0} : totals;
    }

    public List<RecentDecision> recentDecisions() {
        return jdbc.query("""
                SELECT a.action,
                       COALESCE(f.headline, feat.headline, a.detail, '') AS headline,
                       a.occurred_at,
                       m.veto,
                       COALESCE(feat.object_tokens, '') AS object_tokens,
                       COALESCE(s.title, e.core_headline) AS candidate_title,
                       feat.action_lemma,
                       m.object_score,
                       m.cosine,
                       m.entity_score,
                       m.time_score,
                       m.lemma_score,
                       m.place_score
                FROM cluster.fact_audit a
                LEFT JOIN ingest.fact_article f ON f.article_key = a.article_key
                LEFT JOIN cluster.fact_membership m ON m.article_key = a.article_key
                LEFT JOIN cluster.fact_feature feat
                  ON feat.article_key = a.article_key AND feat.embedder_version = ?
                LEFT JOIN cluster.dim_event e ON e.event_key = COALESCE(m.event_key, a.event_key)
                LEFT JOIN PUBLIC.dim_story s ON s.story_key = e.story_key
                WHERE a.action IN ('CREATE', 'ASSIGN', 'REVIEW', 'DEDUPE', 'REJECT', 'SPLIT', 'REASSIGN')
                ORDER BY a.occurred_at DESC, a.audit_key DESC
                FETCH FIRST 20 ROWS ONLY
                """, (rs, row) -> new RecentDecision(
                rs.getString("action"),
                rs.getString("headline"),
                instant(rs, "occurred_at"),
                rs.getString("veto"),
                rs.getString("object_tokens"),
                rs.getString("candidate_title"),
                rs.getString("action_lemma"),
                score(rs, "object_score"),
                score(rs, "cosine"),
                score(rs, "entity_score"),
                score(rs, "time_score"),
                score(rs, "lemma_score"),
                score(rs, "place_score")), Embedder.VERSION);
    }

    public List<WatchRun> recentRuns() {
        return jdbc.query("""
                SELECT started_at, articles_seen, cache_hits, candidates_scored,
                       assigned, created, reviewed, elapsed_ms
                FROM cluster.fact_run
                ORDER BY started_at DESC, run_key DESC
                FETCH FIRST 12 ROWS ONLY
                """, (rs, row) -> new WatchRun(
                instant(rs, "started_at"),
                rs.getInt("articles_seen"),
                rs.getInt("cache_hits"),
                rs.getInt("candidates_scored"),
                rs.getInt("assigned"),
                rs.getInt("created"),
                rs.getInt("reviewed"),
                rs.getLong("elapsed_ms")));
    }

    /** Runs in the window, oldest first, capped so the chart stays readable. */
    public List<WatchRun> chartRuns(Instant since) {
        List<WatchRun> newest = jdbc.query("""
                SELECT started_at, articles_seen, cache_hits, candidates_scored,
                       assigned, created, reviewed, elapsed_ms
                FROM cluster.fact_run
                WHERE started_at >= ?
                ORDER BY started_at DESC, run_key DESC
                FETCH FIRST 300 ROWS ONLY
                """, (rs, row) -> new WatchRun(
                instant(rs, "started_at"),
                rs.getInt("articles_seen"),
                rs.getInt("cache_hits"),
                rs.getInt("candidates_scored"),
                rs.getInt("assigned"),
                rs.getInt("created"),
                rs.getInt("reviewed"),
                rs.getLong("elapsed_ms")), ts(since));
        return newest.reversed();
    }

    public List<Revoked> revoked() {
        return jdbc.query("""
                SELECT m.article_key, m.event_key
                FROM cluster.fact_membership m
                JOIN ingest.fact_article f ON f.article_key = m.article_key
                WHERE f.headline IS NULL AND m.state = 'APPROVED'
                """, (rs, row) -> new Revoked(rs.getLong("article_key"), rs.getLong("event_key")));
    }

    public List<Long> heldEvents() {
        return jdbc.queryForList("""
                SELECT e.event_key
                FROM cluster.dim_event e
                WHERE e.story_key IS NULL
                  AND EXISTS (
                      SELECT 1 FROM cluster.fact_membership m
                      WHERE m.event_key = e.event_key AND m.state = 'APPROVED' AND m.duplicate_of IS NULL
                  )
                ORDER BY e.event_key
                """, Long.class);
    }

    /** True once a headline has been labelled, so a second pass over the same row does nothing. */
    public boolean hasMembership(long articleKey) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", Integer.class, articleKey);
        return count != null && count > 0;
    }

    public boolean publicUrlExists(String url) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM PUBLIC.fact_article WHERE url = ?", Integer.class, url);
        return count != null && count > 0;
    }

    /**
     * Copies a granted feed photo onto a clustered article that has none.
     * A logo, pixel, or share default stays off the card. Pages are not fetched.
     */
    public int copyClusteredPhotos() {
        List<MissingPhoto> missing = new ArrayList<>();
        jdbc.query("""
                SELECT a.article_key, f.image_url
                FROM PUBLIC.fact_article a
                JOIN PUBLIC.dim_story s ON s.story_key = a.story_key AND s.origin = 'CLUSTERED'
                JOIN ingest.dim_article d ON d.canonical_url = a.url
                JOIN ingest.fact_article f ON f.article_key = d.article_key
                WHERE a.image_url IS NULL
                  AND f.image_url IS NOT NULL
                """, rs -> {
            String photo = ArticleFetchService.storyPhoto(rs.getString("image_url"));
            if (photo != null) {
                missing.add(new MissingPhoto(rs.getLong("article_key"), photo));
            }
        });
        int copied = 0;
        for (MissingPhoto photo : missing) {
            copied += jdbc.update("""
                    UPDATE PUBLIC.fact_article
                    SET image_url = ?
                    WHERE article_key = ? AND image_url IS NULL
                    """, photo.imageUrl(), photo.articleKey());
        }
        return copied;
    }

    public Optional<String> cachedEmbedding(String contentHash) {
        List<String> rows = jdbc.query("""
                SELECT embedding FROM cluster.fact_feature
                WHERE content_hash = ? AND embedder_version = ?
                FETCH FIRST 1 ROW ONLY
                """, (rs, row) -> rs.getString("embedding"), contentHash, Embedder.VERSION);
        return rows.stream().findFirst();
    }

    public void insertFeature(long articleKey, HeadlineFeatures features, String publisherCode, Instant publishedAt) {
        jdbc.update("""
                INSERT INTO cluster.fact_feature (
                    article_key, embedder_version, headline, normalized_headline, content_hash, embedding,
                    people, organizations, places, action_lemma, object_tokens, content_tokens, event_date,
                    publisher_code, published_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                articleKey,
                Embedder.VERSION,
                features.headline(),
                features.normalized(),
                features.contentHash(),
                Embedder.encode(features.vector() == null ? new float[Embedder.DIMENSIONS] : features.vector()),
                join(features.people()),
                join(features.organizations()),
                join(features.places()),
                features.lemma(),
                String.join(" ", features.objectTokens()),
                String.join(" ", features.contentTokens()),
                publishedAt == null ? null : com.newsrater.model.DateKeys.toKey(publishedAt),
                publisherCode,
                ts(publishedAt));
    }

    public List<EventView> candidateEvents(Set<String> tokens, Instant since) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<String> values = tokens.stream().limit(MAX_RETRIEVAL_TOKENS).toList();
        String placeholders = String.join(", ", values.stream().map(ignored -> "?").toList());
        List<Object> args = new ArrayList<>(values);
        args.add(ts(since));
        List<Long> keys = jdbc.query("""
                SELECT DISTINCT e.event_key
                FROM cluster.dim_event e
                JOIN cluster.fact_posting p ON p.event_key = e.event_key
                WHERE p.token IN (%s)
                  AND (e.published_at IS NULL OR e.published_at >= ?)
                """.formatted(placeholders), (rs, row) -> rs.getLong(1), args.toArray());
        List<EventView> events = new ArrayList<>();
        for (Long key : keys) {
            EventView event = loadEvent(key);
            if (event != null) {
                events.add(event);
            }
        }
        return events;
    }

    public long insertEvent(long coreArticleKey, String headline, Instant publishedAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO cluster.dim_event (
                        story_key, core_article_key, core_headline, confirmed_tokens, member_version,
                        approved_content_hash, confidence, published_at, opened_at)
                    VALUES (NULL, ?, ?, '', 0, NULL, 1, ?, ?)
                    """, new String[] {"event_key"});
            ps.setLong(1, coreArticleKey);
            ps.setString(2, headline);
            ps.setObject(3, offset(publishedAt));
            ps.setObject(4, offset(Instant.now()));
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new IllegalStateException("event key was not generated");
        }
        return key.longValue();
    }

    public void insertMembership(
            long articleKey,
            Long eventKey,
            String state,
            ClusterScores scores,
            String veto,
            String actor,
            Long duplicateOf,
            List<String> shared) {
        jdbc.update("""
                INSERT INTO cluster.fact_membership (
                    article_key, event_key, state, object_score, cosine, entity_score, time_score,
                    lemma_score, place_score, veto, actor, duplicate_of, shared_entities)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                articleKey,
                eventKey,
                state,
                scores.objectScore(),
                scores.cosine(),
                scores.entityScore(),
                scores.timeScore(),
                scores.lemmaScore(),
                scores.placeScore(),
                veto,
                actor,
                duplicateOf,
                shared == null || shared.isEmpty() ? null : String.join(", ", shared));
    }

    public void updateMembership(
            long membershipKey,
            Long eventKey,
            String state,
            ClusterScores scores,
            String veto,
            String actor,
            Long duplicateOf,
            List<String> shared) {
        jdbc.update("""
                UPDATE cluster.fact_membership
                SET event_key = ?, state = ?, object_score = ?, cosine = ?, entity_score = ?,
                    time_score = ?, lemma_score = ?, place_score = ?, veto = ?, actor = ?,
                    duplicate_of = ?, shared_entities = ?
                WHERE membership_key = ?
                """,
                eventKey,
                state,
                scores.objectScore(),
                scores.cosine(),
                scores.entityScore(),
                scores.timeScore(),
                scores.lemmaScore(),
                scores.placeScore(),
                veto,
                actor,
                duplicateOf,
                shared == null || shared.isEmpty() ? null : String.join(", ", shared),
                membershipKey);
    }

    public Long duplicateTarget(long eventKey, String normalized, long articleKey) {
        List<Long> keys = jdbc.query("""
                SELECT m.article_key
                FROM cluster.fact_membership m
                JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = ?
                WHERE m.event_key = ? AND f.normalized_headline = ? AND m.article_key <> ?
                ORDER BY m.article_key
                FETCH FIRST 1 ROW ONLY
                """, (rs, row) -> rs.getLong(1), Embedder.VERSION, eventKey, normalized, articleKey);
        return keys.isEmpty() ? null : keys.get(0);
    }

    public void addConfirmed(long eventKey, HeadlineFeatures features) {
        EventHeader header = header(eventKey);
        if (header == null) {
            return;
        }
        LinkedHashSet<String> lines = new LinkedHashSet<>(split(header.confirmed()));
        features.people().forEach(person -> lines.add("person:" + person));
        features.organizations().forEach(org -> lines.add("org:" + org));
        features.places().forEach(place -> lines.add("place:" + place));
        jdbc.update(
                "UPDATE cluster.dim_event SET confirmed_tokens = ? WHERE event_key = ?",
                String.join("\n", lines),
                eventKey);
    }

    public void replacePostings(long eventKey) {
        jdbc.update("DELETE FROM cluster.fact_posting WHERE event_key = ?", eventKey);
        EventView event = loadEvent(eventKey);
        if (event == null || event.core() == null) {
            return;
        }
        HeadlineFeatures core = event.core();
        insertTokens(eventKey, core.objectTokens(), "object");
        insertTokens(eventKey, core.contentTokens(), "content");
        insertTokens(eventKey, event.people(), "person");
        insertTokens(eventKey, event.organizations(), "organization");
        insertTokens(eventKey, event.places(), "place");
        if (core.lemma() != null && !core.lemma().isBlank()) {
            insertTokens(eventKey, Set.of(core.lemma()), "lemma");
        }
    }

    public void retargetCore(long eventKey, long articleKey, String headline, Instant publishedAt) {
        jdbc.update("""
                UPDATE cluster.dim_event
                SET core_article_key = ?, core_headline = ?, published_at = ?, confirmed_tokens = ''
                WHERE event_key = ?
                """, articleKey, headline, ts(publishedAt), eventKey);
    }

    public void moveMemberships(long fromEvent, long toEvent) {
        jdbc.update(
                "UPDATE cluster.fact_membership SET event_key = ? WHERE event_key = ?",
                toEvent, fromEvent);
    }

    public void deleteEvent(long eventKey) {
        jdbc.update("DELETE FROM cluster.fact_lesson WHERE event_key = ?", eventKey);
        jdbc.update("DELETE FROM cluster.fact_posting WHERE event_key = ?", eventKey);
        jdbc.update("DELETE FROM cluster.fact_briefing WHERE event_key = ?", eventKey);
        jdbc.update("UPDATE cluster.dim_event SET story_key = NULL WHERE event_key = ?", eventKey);
        jdbc.update("DELETE FROM cluster.dim_event WHERE event_key = ?", eventKey);
    }

    public Optional<Membership> membership(long membershipKey) {
        return membershipWhere("m.membership_key = ?", membershipKey);
    }

    public Optional<Membership> membershipOfArticle(long articleKey) {
        return membershipWhere("m.article_key = ?", articleKey);
    }

    private Optional<Membership> membershipWhere(String where, long key) {
        List<Membership> rows = jdbc.query("""
                SELECT m.membership_key, m.article_key, m.event_key, m.state, m.duplicate_of, a.publisher_code,
                       m.actor, m.veto
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE %s
                """.formatted(where), (rs, row) -> new Membership(
                rs.getLong("membership_key"),
                rs.getLong("article_key"),
                nullableLong(rs, "event_key"),
                rs.getString("state"),
                nullableLong(rs, "duplicate_of"),
                rs.getString("publisher_code"),
                rs.getString("actor"),
                rs.getString("veto")), key);
        return rows.stream().findFirst();
    }

    /** Waiting articles, so a stricter rule can let the weak ones open their own stories. */
    public List<PendingHold> pendingHolds() {
        return jdbc.query("""
                SELECT article_key, event_key
                FROM cluster.fact_membership
                WHERE state = 'PENDING' AND event_key IS NOT NULL
                """, (rs, row) -> new PendingHold(rs.getLong("article_key"), nullableLong(rs, "event_key")));
    }

    /** True when a reviewer already answered this article and that answer has not been undone. */
    public boolean hasOpenReviewVerdict(long articleKey) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_correction
                WHERE article_key = ? AND review_verdict = TRUE AND reversed_at IS NULL
                """, Integer.class, articleKey);
        return count != null && count > 0;
    }

    /**
     * Removes a waiting membership so the headline can be scored again. Leaves an answered row alone.
     * Returns true when a waiting row was removed.
     */
    public boolean releaseHold(long articleKey) {
        int removed = jdbc.update("""
                DELETE FROM cluster.fact_membership
                WHERE article_key = ? AND state = 'PENDING'
                """, articleKey);
        if (removed == 0) {
            return false;
        }
        jdbc.update("DELETE FROM cluster.fact_lesson WHERE article_key = ?", articleKey);
        jdbc.update("DELETE FROM cluster.fact_trace WHERE article_key = ?", articleKey);
        jdbc.update("DELETE FROM cluster.fact_feature WHERE article_key = ?", articleKey);
        return true;
    }

    public List<com.newsrater.dto.ClusterReviewDto> pending() {
        return jdbc.query("""
                SELECT m.membership_key, m.event_key, e.story_key, fa.headline,
                       COALESCE(s.title, e.core_headline) AS candidate_title,
                       f.object_tokens, m.veto, m.object_score, m.cosine, m.entity_score,
                       m.time_score, m.lemma_score, m.place_score, m.shared_entities
                FROM cluster.fact_membership m
                JOIN cluster.dim_event e ON e.event_key = m.event_key
                JOIN ingest.fact_article fa ON fa.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = ?
                LEFT JOIN PUBLIC.dim_story s ON s.story_key = e.story_key
                WHERE m.state = 'PENDING'
                ORDER BY m.membership_key
                """, (rs, row) -> new com.newsrater.dto.ClusterReviewDto(
                rs.getLong("membership_key"),
                rs.getLong("event_key"),
                nullableLong(rs, "story_key"),
                rs.getString("headline"),
                rs.getString("candidate_title"),
                rs.getString("object_tokens") == null ? "" : rs.getString("object_tokens"),
                rs.getString("veto"),
                rs.getDouble("object_score"),
                rs.getDouble("cosine"),
                rs.getDouble("entity_score"),
                rs.getDouble("time_score"),
                rs.getDouble("lemma_score"),
                rs.getDouble("place_score"),
                splitList(rs.getString("shared_entities"))),
                Embedder.VERSION);
    }

    public PublishSnapshot loadPublish(long eventKey) {
        EventHeader header = header(eventKey);
        if (header == null) {
            return null;
        }
        List<PublishArticle> articles = jdbc.query("""
                SELECT m.article_key, m.duplicate_of, a.canonical_url, fa.headline, fa.image_url,
                       f.people, f.organizations, f.places, f.object_tokens, f.action_lemma,
                       f.normalized_headline, f.content_hash, f.publisher_code, f.published_at,
                       p.name AS publisher_name
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                JOIN ingest.fact_article fa ON fa.article_key = m.article_key
                JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = ?
                LEFT JOIN ingest.dim_publisher p
                  ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.event_key = ? AND m.state = 'APPROVED'
                ORDER BY f.published_at NULLS LAST, m.article_key
                """, (rs, row) -> new PublishArticle(
                rs.getLong("article_key"),
                nullableLong(rs, "duplicate_of"),
                rs.getString("canonical_url"),
                rs.getString("headline"),
                rs.getString("publisher_code"),
                rs.getString("publisher_name"),
                rs.getString("normalized_headline"),
                rs.getString("content_hash"),
                rs.getString("action_lemma"),
                tokens(rs.getString("object_tokens")),
                lines(rs.getString("people")),
                lines(rs.getString("organizations")),
                lines(rs.getString("places")),
                instant(rs, "published_at"),
                rs.getString("image_url")),
                Embedder.VERSION, eventKey);
        String overview = jdbc.query("""
                SELECT overview FROM cluster.fact_briefing
                WHERE event_key = ?
                ORDER BY briefing_key DESC
                FETCH FIRST 1 ROW ONLY
                """, (rs, row) -> rs.getString(1), eventKey).stream().findFirst().orElse(null);
        return new PublishSnapshot(header, articles, overview);
    }

    public void appendBriefing(long eventKey, long version, String overview, String cited, String hash) {
        jdbc.update("""
                INSERT INTO cluster.fact_briefing (
                    event_key, member_version, overview, cited_article_keys, approved_content_hash, written_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, eventKey, version, cap(overview), cited, hash, ts(Instant.now()));
        jdbc.update("""
                UPDATE cluster.dim_event
                SET member_version = ?, approved_content_hash = ?
                WHERE event_key = ?
                """, version, hash, eventKey);
    }

    public void clearStory(long eventKey) {
        jdbc.update("UPDATE cluster.dim_event SET story_key = NULL WHERE event_key = ?", eventKey);
    }

    public void setStoryKey(long eventKey, Long storyKey) {
        jdbc.update("UPDATE cluster.dim_event SET story_key = ? WHERE event_key = ?", storyKey, eventKey);
    }

    public boolean storyExists(long storyKey) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM PUBLIC.dim_story WHERE story_key = ?", Integer.class, storyKey);
        return count != null && count > 0;
    }

    public boolean granted(String publisherCode) {
        if (publisherCode == null) {
            return false;
        }
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.dim_source
                WHERE publisher_code = ? AND is_current = TRUE AND approved = TRUE AND enabled = TRUE
                """, Integer.class, publisherCode);
        return count != null && count > 0;
    }

    public void markState(long articleKey, String state, String actor) {
        jdbc.update(
                "UPDATE cluster.fact_membership SET state = ?, actor = ? WHERE article_key = ?",
                state, actor, articleKey);
    }

    public long audit(String action, Long eventKey, Long articleKey, String actor, String detail) {
        return audit(action, eventKey, articleKey, actor, detail, null, null);
    }

    /**
     * One decision or action. A human action also records the membership state and group it had
     * before, so the original algorithm decision can be told apart from the correction.
     */
    public long audit(String action, Long eventKey, Long articleKey, String actor, String detail,
                      String priorState, Long priorEventKey) {
        String who = actor == null ? "cluster" : actor;
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO cluster.fact_audit (
                        action, event_key, article_key, actor, detail, occurred_at,
                        algorithm_version, prior_state, prior_event_key, correlation_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, new String[] {"audit_key"});
            ps.setString(1, action);
            if (eventKey == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, eventKey);
            }
            if (articleKey == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, articleKey);
            }
            ps.setString(4, who);
            ps.setString(5, cap(detail));
            ps.setObject(6, offset(Instant.now()));
            ps.setString(7, version.id());
            ps.setString(8, priorState);
            if (priorEventKey == null) {
                ps.setNull(9, Types.BIGINT);
            } else {
                ps.setLong(9, priorEventKey);
            }
            String correlation = com.newsrater.audit.ActivityCorrelation.get();
            if (correlation == null || correlation.isBlank()) {
                ps.setNull(10, Types.VARCHAR);
            } else {
                ps.setString(10, correlation);
            }
            return ps;
        }, keys);
        Number key = keys.getKey();
        long auditKey = key == null ? 0L : key.longValue();
        events.publishEvent(new ClusterNoted(auditKey, action, eventKey, articleKey, who));
        return auditKey;
    }

    public void insertTraces(long articleKey, Long createdEventKey, ClusterTrace traced, long elapsedMs) {
        ClusterDecision decision = traced.decision();
        Long chosenEvent = decision.kind() == ClusterDecision.Kind.CREATE ? createdEventKey : decision.eventKey();
        insertTrace(
                articleKey, chosenEvent, 0, true, decision.scores(), 0, false,
                decision.kind() == ClusterDecision.Kind.ASSIGN,
                decision.kind() == ClusterDecision.Kind.REVIEW,
                decision.veto(), decision.duplicate(), elapsedMs);
        for (ClusterCandidate candidate : traced.candidates()) {
            insertTrace(
                    articleKey, candidate.eventKey(), candidate.rank(), candidate.chosen(), candidate.scores(),
                    candidate.contentOverlap(), candidate.identical(), candidate.assign(), candidate.hold(),
                    candidate.veto(), candidate.duplicate(), null);
        }
    }

    public Long storyKey(long eventKey) {
        List<Long> keys = jdbc.query(
                "SELECT story_key FROM cluster.dim_event WHERE event_key = ?",
                (rs, row) -> nullableLong(rs, "story_key"),
                eventKey);
        return keys.isEmpty() ? null : keys.get(0);
    }

    public Long eventForStory(long storyKey) {
        List<Long> keys = jdbc.query(
                "SELECT event_key FROM cluster.dim_event WHERE story_key = ?",
                (rs, row) -> rs.getLong(1),
                storyKey);
        return keys.isEmpty() ? null : keys.get(0);
    }

    public long memberVersion(long eventKey) {
        Long version = jdbc.queryForObject(
                "SELECT member_version FROM cluster.dim_event WHERE event_key = ?", Long.class, eventKey);
        return version == null ? 0L : version;
    }

    public String canonicalUrl(long articleKey) {
        List<String> urls = jdbc.queryForList(
                "SELECT canonical_url FROM ingest.dim_article WHERE article_key = ?", String.class, articleKey);
        return urls.isEmpty() ? null : urls.get(0);
    }

    public void insertRun(int seen, int cacheHits, int scored, int assigned, int created, int reviewed, long elapsedMs) {
        jdbc.update("""
                INSERT INTO cluster.fact_run (
                    articles_seen, cache_hits, candidates_scored, assigned, created, reviewed, elapsed_ms, started_at,
                    algorithm_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, seen, cacheHits, scored, assigned, created, reviewed, elapsedMs, ts(Instant.now()), version.id());
    }

    /** An administrator's headline for the group, or null to use the core headline. */
    public void setTitleOverride(long eventKey, String title) {
        jdbc.update("UPDATE cluster.dim_event SET title_override = ? WHERE event_key = ?", cap(title), eventKey);
    }

    /** Points the group at another core article and re-reads its confirmed entities. */
    public void retargetCoreToEarliest(long eventKey) {
        List<MemberRef> remaining = members(eventKey).stream()
                .filter(member -> !"REJECTED".equals(member.state()) && !"UNPUBLISHABLE".equals(member.state()))
                .toList();
        if (remaining.isEmpty()) {
            return;
        }
        MemberRef next = remaining.get(0);
        HeadlineFeatures features = loadFeatures(next.articleKey());
        if (features == null) {
            return;
        }
        retargetCore(eventKey, next.articleKey(), features.headline(), next.publishedAt());
        addConfirmed(eventKey, features);
    }

    public EventView loadEvent(long eventKey) {
        EventHeader header = header(eventKey);
        if (header == null) {
            return null;
        }
        HeadlineFeatures core = loadFeatures(header.coreArticleKey());
        if (core == null) {
            return null;
        }
        Confirmed confirmed = Confirmed.parse(header.confirmed());
        List<String> headlines = jdbc.query("""
                SELECT f.normalized_headline
                FROM cluster.fact_membership m
                JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = ?
                WHERE m.event_key = ? AND m.state IN ('APPROVED', 'PENDING')
                """, (rs, row) -> rs.getString(1), Embedder.VERSION, eventKey);
        return new EventView(
                eventKey,
                header.coreArticleKey(),
                header.coreHeadline(),
                header.publishedAt(),
                core,
                confirmed.people(),
                confirmed.organizations(),
                confirmed.places(),
                Set.copyOf(headlines),
                lessons(eventKey));
    }

    /**
     * Remembers the subject of a held article on its story. A reversed row is ignored on the next score.
     */
    public void insertLesson(
            long eventKey, long articleKey, String polarity, String lemma, Set<String> objectTokens, Long actionKey) {
        jdbc.update("""
                INSERT INTO cluster.fact_lesson (
                    event_key, article_key, polarity, object_tokens, action_lemma, action_key)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                eventKey,
                articleKey,
                polarity,
                objectTokens == null || objectTokens.isEmpty() ? null : String.join(" ", objectTokens),
                lemma,
                new SqlParameterValue(Types.BIGINT, actionKey));
    }

    /** Drops every active lesson for this article on this story. Used when the hold is restored. */
    public void reverseLessonsForArticle(long articleKey, long eventKey) {
        jdbc.update("""
                UPDATE cluster.fact_lesson SET reversed_at = ?
                WHERE article_key = ? AND event_key = ? AND reversed_at IS NULL
                """, ts(Instant.now()), articleKey, eventKey);
    }

    /** Drops the lesson written for one Management change. */
    public void reverseLessonsForAction(long actionKey) {
        jdbc.update("""
                UPDATE cluster.fact_lesson SET reversed_at = ?
                WHERE action_key = ? AND reversed_at IS NULL
                """, ts(Instant.now()), actionKey);
    }

    private List<ObjectLesson> lessons(long eventKey) {
        return jdbc.query("""
                SELECT polarity, action_lemma, object_tokens
                FROM cluster.fact_lesson
                WHERE event_key = ? AND reversed_at IS NULL
                ORDER BY lesson_key
                """, (rs, row) -> new ObjectLesson(
                rs.getString("polarity"),
                rs.getString("action_lemma"),
                tokens(rs.getString("object_tokens"))), eventKey);
    }

    public HeadlineFeatures loadFeatures(long articleKey) {
        List<HeadlineFeatures> rows = jdbc.query("""
                SELECT headline, normalized_headline, content_hash, embedding, people, organizations, places,
                       action_lemma, object_tokens, content_tokens
                FROM cluster.fact_feature
                WHERE article_key = ? AND embedder_version = ?
                """, (rs, row) -> new HeadlineFeatures(
                rs.getString("headline"),
                rs.getString("normalized_headline"),
                rs.getString("content_hash"),
                Embedder.decode(rs.getString("embedding")),
                rs.getString("action_lemma"),
                tokens(rs.getString("object_tokens")),
                tokens(rs.getString("content_tokens")),
                lines(rs.getString("people")),
                lines(rs.getString("organizations")),
                lines(rs.getString("places"))), articleKey, Embedder.VERSION);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<MemberRef> members(long eventKey) {
        return jdbc.query("""
                SELECT m.membership_key, m.article_key, m.state, f.published_at, f.headline
                FROM cluster.fact_membership m
                LEFT JOIN cluster.fact_feature f
                  ON f.article_key = m.article_key AND f.embedder_version = ?
                WHERE m.event_key = ?
                ORDER BY f.published_at NULLS LAST, m.article_key
                """, (rs, row) -> new MemberRef(
                rs.getLong("membership_key"),
                rs.getLong("article_key"),
                rs.getString("state"),
                instant(rs, "published_at"),
                rs.getString("headline")), Embedder.VERSION, eventKey);
    }

    private void insertTokens(long eventKey, Set<String> tokens, String kind) {
        for (String token : tokens) {
            if (token == null || token.isBlank()) {
                continue;
            }
            String value = token.length() > 255 ? token.substring(0, 255) : token;
            jdbc.update("""
                    INSERT INTO cluster.fact_posting (event_key, token, kind)
                    SELECT ?, ?, ? WHERE NOT EXISTS (
                        SELECT 1 FROM cluster.fact_posting
                        WHERE event_key = ? AND token = ? AND kind = ?
                    )
                    """, eventKey, value, kind, eventKey, value, kind);
        }
    }

    private EventHeader header(long eventKey) {
        List<EventHeader> rows = jdbc.query("""
                SELECT event_key, story_key, core_article_key, core_headline, confirmed_tokens,
                       member_version, approved_content_hash, published_at, title_override
                FROM cluster.dim_event WHERE event_key = ?
                """, (rs, row) -> new EventHeader(
                rs.getLong("event_key"),
                nullableLong(rs, "story_key"),
                rs.getLong("core_article_key"),
                rs.getString("core_headline"),
                rs.getString("confirmed_tokens"),
                rs.getLong("member_version"),
                rs.getString("approved_content_hash"),
                instant(rs, "published_at"),
                rs.getString("title_override")), eventKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public EventHeader eventHeader(long eventKey) {
        return header(eventKey);
    }

    private static String join(Set<String> values) {
        return values == null || values.isEmpty() ? null : String.join("\n", values);
    }

    private static Set<String> lines(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String line : raw.split("\n")) {
            if (!line.isBlank()) {
                values.add(line.trim());
            }
        }
        return Set.copyOf(values);
    }

    private static Set<String> tokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String token : raw.split(" ")) {
            if (!token.isBlank()) {
                values.add(token.trim());
            }
        }
        return Set.copyOf(values);
    }

    private static List<String> split(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return List.of(raw.split("\n"));
    }

    private static List<String> splitList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) {
                values.add(part.trim());
            }
        }
        return List.copyOf(values);
    }

    private static String cap(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 4000 ? value : value.substring(0, 4000);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static double score(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? 0d : value;
    }

    private void insertTrace(
            long articleKey,
            Long eventKey,
            int rank,
            boolean chosen,
            ClusterScores scores,
            int contentOverlap,
            boolean identical,
            boolean assign,
            boolean hold,
            String veto,
            boolean duplicate,
            Long elapsedMs) {
        jdbc.update("""
                INSERT INTO cluster.fact_trace (
                    article_key, event_key, rank_no, chosen, object_score, cosine, entity_score, time_score,
                    lemma_score, place_score, content_overlap, identical, assign_match, hold_match, veto,
                    duplicate_match, elapsed_ms, occurred_at, algorithm_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                articleKey,
                eventKey,
                rank,
                chosen,
                scores.objectScore(),
                scores.cosine(),
                scores.entityScore(),
                scores.timeScore(),
                scores.lemmaScore(),
                scores.placeScore(),
                contentOverlap,
                identical,
                assign,
                hold,
                veto,
                duplicate,
                elapsedMs,
                ts(Instant.now()),
                version.id());
    }

    public void insertDistribution(
            Long eventKey,
            Long storyKey,
            Long memberVersion,
            int left,
            int leanLeft,
            int center,
            int leanRight,
            int right,
            int untracked,
            int tracked,
            int leftPct,
            int centerPct,
            int rightPct,
            String reason,
            Long articleKey,
            String outletBias) {
        jdbc.update("""
                INSERT INTO cluster.fact_distribution (
                    event_key, story_key, member_version, left_count, lean_left_count, center_count,
                    lean_right_count, right_count, untracked_count, tracked_total, left_pct, center_pct,
                    right_pct, reason_code, article_key, outlet_bias, occurred_at, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                eventKey, storyKey, memberVersion, left, leanLeft, center, leanRight, right, untracked,
                tracked, leftPct, centerPct, rightPct, reason, articleKey, outletBias, ts(Instant.now()),
                com.newsrater.audit.ActivityCorrelation.get());
    }

    private static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, offset(instant));
    }

    private static OffsetDateTime offset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    public record Incoming(
            long articleKey, String url, String publisherCode, String headline, Instant publishedAt, Instant updatedAt) {
    }

    public record RecentDecision(
            String action,
            String headline,
            Instant occurredAt,
            String veto,
            String objectTokens,
            String candidateTitle,
            String lemma,
            double objectScore,
            double cosine,
            double entityScore,
            double timeScore,
            double lemmaScore,
            double placeScore) {
    }

    public record WatchRun(
            Instant startedAt,
            int seen,
            int cacheHits,
            int scored,
            int assigned,
            int created,
            int reviewed,
            long elapsedMs) {
    }

    private record MissingPhoto(long articleKey, String imageUrl) {
    }

    public record Revoked(long articleKey, long eventKey) {
    }

    public record PendingHold(long articleKey, Long eventKey) {
    }

    public record Membership(
            long membershipKey,
            long articleKey,
            Long eventKey,
            String state,
            Long duplicateOf,
            String publisherCode,
            String actor,
            String veto) {
    }

    public record MemberRef(long membershipKey, long articleKey, String state, Instant publishedAt, String headline) {
    }

    public record PublishArticle(
            long articleKey,
            Long duplicateOf,
            String url,
            String headline,
            String publisherCode,
            String publisherName,
            String normalized,
            String contentHash,
            String lemma,
            Set<String> objectTokens,
            Set<String> people,
            Set<String> organizations,
            Set<String> places,
            Instant publishedAt,
            String imageUrl) {
    }

    public record PublishSnapshot(EventHeader header, List<PublishArticle> articles, String overview) {
    }

    public record EventHeader(
            long eventKey,
            Long storyKey,
            long coreArticleKey,
            String coreHeadline,
            String confirmed,
            long memberVersion,
            String approvedHash,
            Instant publishedAt,
            String titleOverride) {
    }

    private record Confirmed(Set<String> people, Set<String> organizations, Set<String> places) {
        private static Confirmed parse(String raw) {
            LinkedHashSet<String> people = new LinkedHashSet<>();
            LinkedHashSet<String> organizations = new LinkedHashSet<>();
            LinkedHashSet<String> places = new LinkedHashSet<>();
            if (raw != null) {
                for (String line : raw.split("\n")) {
                    if (line.startsWith("person:")) {
                        people.add(line.substring("person:".length()));
                    } else if (line.startsWith("org:")) {
                        organizations.add(line.substring("org:".length()));
                    } else if (line.startsWith("place:")) {
                        places.add(line.substring("place:".length()));
                    }
                }
            }
            return new Confirmed(Set.copyOf(people), Set.copyOf(organizations), Set.copyOf(places));
        }
    }
}
