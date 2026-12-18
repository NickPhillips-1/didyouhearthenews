package com.newsrater.management;

import com.newsrater.cluster.Embedder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Every article associated with a group, in any state, with the evidence that was stored for it:
 * the grouping step's first decision, its decision trace, the scores still on the membership row,
 * and the headline token sets. Three set-based queries per group.
 */
@Component
public class StoryMembers {

    private static final int CHUNK = 400;

    private final JdbcTemplate jdbc;

    public StoryMembers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Member> ofEvent(long eventKey) {
        List<Member> members = jdbc.query("""
                SELECT m.membership_key, m.article_key, m.event_key, m.state, m.actor, m.veto, m.duplicate_of,
                       m.object_score, m.cosine, m.entity_score, m.time_score, m.lemma_score, m.place_score,
                       m.shared_entities, a.publisher_code, a.canonical_url, a.inserted_at,
                       COALESCE(fa.headline, f.headline) AS headline,
                       COALESCE(f.published_at, fa.published_at) AS published_at,
                       p.name AS publisher_name,
                       f.normalized_headline, f.object_tokens, f.content_tokens, f.people, f.organizations,
                       f.places, f.action_lemma
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                LEFT JOIN ingest.fact_article fa ON fa.article_key = m.article_key
                LEFT JOIN cluster.fact_feature f ON f.article_key = m.article_key AND f.embedder_version = ?
                LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                WHERE m.event_key = ?
                ORDER BY COALESCE(f.published_at, fa.published_at) NULLS LAST, m.article_key
                """, (rs, row) -> new Member(
                rs.getLong("membership_key"),
                rs.getLong("article_key"),
                Rates.nullableLong(rs, "event_key"),
                rs.getString("state"),
                rs.getString("actor"),
                rs.getString("veto"),
                Rates.nullableLong(rs, "duplicate_of"),
                Rates.nullableDouble(rs, "object_score"),
                Rates.nullableDouble(rs, "cosine"),
                Rates.nullableDouble(rs, "entity_score"),
                Rates.nullableDouble(rs, "time_score"),
                Rates.nullableDouble(rs, "lemma_score"),
                Rates.nullableDouble(rs, "place_score"),
                rs.getString("shared_entities"),
                rs.getString("publisher_code"),
                rs.getString("publisher_name"),
                rs.getString("canonical_url"),
                Rates.instant(rs, "inserted_at"),
                rs.getString("headline"),
                Rates.instant(rs, "published_at"),
                rs.getString("normalized_headline") == null ? null : new Features(
                        rs.getString("normalized_headline"),
                        words(rs.getString("object_tokens")),
                        words(rs.getString("content_tokens")),
                        lines(rs.getString("people")),
                        lines(rs.getString("organizations")),
                        lines(rs.getString("places")),
                        rs.getString("action_lemma"))), Embedder.VERSION, eventKey);
        return members;
    }

    /** The grouping step's first decision and the newest administrator action, per article. */
    public Map<Long, History> history(Collection<Long> articleKeys) {
        Map<Long, History> histories = new HashMap<>();
        for (List<Long> chunk : chunks(articleKeys)) {
            jdbc.query("""
                    SELECT article_key, audit_key, action, actor, event_key, occurred_at, algorithm_version
                    FROM cluster.fact_audit
                    WHERE article_key IN (%s)
                    ORDER BY audit_key
                    """.formatted(marks(chunk.size())), rs -> {
                long articleKey = rs.getLong("article_key");
                History history = histories.computeIfAbsent(articleKey, ignored -> new History());
                String action = rs.getString("action");
                String actor = rs.getString("actor");
                Instant at = Rates.instant(rs, "occurred_at");
                if ("cluster".equals(actor) && List.of("CREATE", "ASSIGN", "REVIEW", "DEDUPE").contains(action)) {
                    if (history.decision == null) {
                        history.decision = action;
                        history.decidedAt = at;
                        history.decisionEvent = Rates.nullableLong(rs, "event_key");
                        history.version = rs.getString("algorithm_version");
                    }
                } else if (!"cluster".equals(actor)) {
                    history.humanAction = action;
                    history.humanAt = at;
                }
            }, chunk.toArray());
        }
        return histories;
    }

    /** Decision traces: the rank-0 summary and how many candidates were scored. */
    public Map<Long, Trace> traces(Collection<Long> articleKeys) {
        Map<Long, Trace> traces = new HashMap<>();
        Map<Long, Integer> candidates = new HashMap<>();
        for (List<Long> chunk : chunks(articleKeys)) {
            jdbc.query("""
                    SELECT article_key, rank_no, event_key, object_score, cosine, entity_score, time_score,
                           lemma_score, place_score, content_overlap, identical, assign_match, hold_match, veto,
                           elapsed_ms, algorithm_version, occurred_at
                    FROM cluster.fact_trace
                    WHERE article_key IN (%s)
                    ORDER BY trace_key
                    """.formatted(marks(chunk.size())), rs -> {
                long articleKey = rs.getLong("article_key");
                int rank = rs.getInt("rank_no");
                if (rank == 0) {
                    traces.putIfAbsent(articleKey, new Trace(
                            Rates.nullableLong(rs, "event_key"),
                            Rates.nullableDouble(rs, "object_score"),
                            Rates.nullableDouble(rs, "cosine"),
                            Rates.nullableDouble(rs, "entity_score"),
                            Rates.nullableDouble(rs, "time_score"),
                            Rates.nullableDouble(rs, "lemma_score"),
                            Rates.nullableDouble(rs, "place_score"),
                            rs.getInt("content_overlap"),
                            rs.getBoolean("identical"),
                            rs.getBoolean("assign_match"),
                            rs.getBoolean("hold_match"),
                            rs.getString("veto"),
                            Rates.nullableLong(rs, "elapsed_ms"),
                            rs.getString("algorithm_version"),
                            0));
                } else {
                    candidates.merge(articleKey, 1, Integer::sum);
                }
            }, chunk.toArray());
        }
        Map<Long, Trace> counted = new HashMap<>();
        traces.forEach((key, trace) -> counted.put(key, trace.withCandidates(candidates.getOrDefault(key, 0))));
        return counted;
    }

    static List<List<Long>> chunks(Collection<Long> keys) {
        List<Long> all = new ArrayList<>(new LinkedHashSet<>(keys));
        List<List<Long>> chunks = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) {
            chunks.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        }
        return chunks;
    }

    static String marks(int count) {
        return String.join(", ", java.util.Collections.nCopies(Math.max(1, count), "?"));
    }

    static Set<String> words(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (String token : raw.split(" ")) {
            if (!token.isBlank()) {
                values.add(token.trim());
            }
        }
        return values;
    }

    static Set<String> lines(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (String line : raw.split("\n")) {
            if (!line.isBlank()) {
                values.add(line.trim());
            }
        }
        return values;
    }

    /** Headline token sets stored by the grouping step. */
    public record Features(
            String normalized,
            Set<String> objectTokens,
            Set<String> contentTokens,
            Set<String> people,
            Set<String> organizations,
            Set<String> places,
            String lemma) {
    }

    public record Member(
            long membershipKey,
            long articleKey,
            Long eventKey,
            String state,
            String actor,
            String veto,
            Long duplicateOf,
            Double objectScore,
            Double cosine,
            Double entityScore,
            Double timeScore,
            Double lemmaScore,
            Double placeScore,
            String sharedEntities,
            String publisherCode,
            String publisherName,
            String url,
            Instant collectedAt,
            String headline,
            Instant publishedAt,
            Features features) {

        public boolean automatic() {
            return "cluster".equals(actor);
        }

        public String sourceName() {
            return publisherName == null || publisherName.isBlank() ? publisherCode : publisherName;
        }

        /** Scores the grouping step left on the row; zeros mean an administrator changed it. */
        public boolean hasScores() {
            return automatic() && objectScore != null && (objectScore > 0 || (cosine != null && cosine > 0));
        }
    }

    /** The decision summary row of a trace, with the number of candidates scored. */
    public record Trace(
            Long eventKey,
            Double objectScore,
            Double cosine,
            Double entityScore,
            Double timeScore,
            Double lemmaScore,
            Double placeScore,
            int contentOverlap,
            boolean identical,
            boolean assign,
            boolean hold,
            String veto,
            Long elapsedMs,
            String version,
            int candidates) {

        Trace withCandidates(int count) {
            return new Trace(eventKey, objectScore, cosine, entityScore, timeScore, lemmaScore, placeScore,
                    contentOverlap, identical, assign, hold, veto, elapsedMs, version, count);
        }
    }

    /** First automatic decision and newest administrator action on one article. */
    public static final class History {
        String decision;
        Instant decidedAt;
        Long decisionEvent;
        String version;
        String humanAction;
        Instant humanAt;

        public String decision() {
            return decision;
        }

        public Instant decidedAt() {
            return decidedAt;
        }

        public String version() {
            return version;
        }

        public String humanAction() {
            return humanAction;
        }
    }
}
