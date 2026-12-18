package com.newsrater.management;

import com.newsrater.cluster.ClusterCandidate;
import com.newsrater.cluster.ClusterDecision;
import com.newsrater.cluster.ClusterEngine;
import com.newsrater.cluster.ClusterStore;
import com.newsrater.cluster.ClusterTrace;
import com.newsrater.cluster.EventView;
import com.newsrater.cluster.HeadlineFeatures;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Scores two collected articles the way the engine would: the later article against a one-article
 * group made from the earlier one's stored features. Used for pair similarity and benchmark replays.
 */
@Component
class PairReplay {

    private final ClusterStore store;
    private final ClusterEngine engine;
    private final JdbcTemplate jdbc;

    PairReplay(ClusterStore store, ClusterEngine engine, JdbcTemplate jdbc) {
        this.store = store;
        this.engine = engine;
        this.jdbc = jdbc;
    }

    record Result(boolean same, Double objectScore, Double cosine) {
    }

    /** Null when either article has no stored features. */
    Result replay(long first, long second) {
        HeadlineFeatures left = store.loadFeatures(first);
        HeadlineFeatures right = store.loadFeatures(second);
        if (left == null || right == null) {
            return null;
        }
        Map<Long, Instant> published = new HashMap<>();
        jdbc.query("""
                SELECT article_key, published_at FROM cluster.fact_feature
                WHERE article_key IN (?, ?) AND embedder_version = 'hashing-v1'
                """, rs -> {
            published.put(rs.getLong("article_key"), Rates.instant(rs, "published_at"));
        }, first, second);
        Instant leftAt = published.get(first);
        Instant rightAt = published.get(second);
        boolean leftFirst = rightAt == null || (leftAt != null && !leftAt.isAfter(rightAt));
        HeadlineFeatures core = leftFirst ? left : right;
        HeadlineFeatures later = leftFirst ? right : left;
        EventView group = new EventView(
                -1L,
                leftFirst ? first : second,
                core.headline(),
                leftFirst ? leftAt : rightAt,
                core,
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(core.normalized()));
        ClusterTrace trace = engine.trace(later, List.of(group), leftFirst ? rightAt : leftAt);
        List<ClusterCandidate> candidates = trace.candidates();
        if (candidates.isEmpty()) {
            return new Result(false, null, null);
        }
        ClusterCandidate scored = candidates.get(0);
        return new Result(
                trace.decision().kind() == ClusterDecision.Kind.ASSIGN,
                Rates.finite(scored.scores().objectScore()),
                Rates.finite(scored.scores().cosine()));
    }
}
