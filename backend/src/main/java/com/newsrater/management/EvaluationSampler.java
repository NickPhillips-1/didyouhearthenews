package com.newsrater.management;

import com.newsrater.cluster.JobRecorder;
import com.newsrater.config.FeatureFlags;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Draws the day's article pairs for the accuracy review. About two thirds come from the two random
 * strata that feed the accuracy numbers; the rest are targeted at close calls, held articles, and
 * possible missed matches, and are reported apart so hard examples never bias reported accuracy.
 *
 * <p>Each pair stores both article ids, the algorithm's prediction, its word overlap and object score,
 * the algorithm version, the sampling method, and how many pairs that stratum had to draw from. A pair
 * already drawn is never drawn again, and an article with no stored features is skipped.
 *
 * <p>The draw runs in its own transaction, catches every failure, and records the task, so a sampling
 * problem cannot interrupt collecting, grouping, or publishing.
 */
@Component
public class EvaluationSampler {

    static final String RANDOM_GROUPED = "RANDOM_GROUPED";
    static final String RANDOM_SEPARATED = "RANDOM_SEPARATED";
    static final String BORDERLINE = "BORDERLINE";
    static final String LOW_CONFIDENCE = "LOW_CONFIDENCE";
    static final String POSSIBLE_MISSED_MATCH = "POSSIBLE_MISSED_MATCH";

    private static final Logger log = LoggerFactory.getLogger(EvaluationSampler.class);

    private final JdbcTemplate jdbc;
    private final EvaluationStore store;
    private final EvaluationSettings settings;
    private final AlgorithmVersionRegistry versions;
    private final GroupingSignals signals;
    private final FeatureFlags flags;
    private final JobRecorder jobs;
    private final TransactionTemplate transactions;

    public EvaluationSampler(
            JdbcTemplate jdbc,
            EvaluationStore store,
            EvaluationSettings settings,
            AlgorithmVersionRegistry versions,
            GroupingSignals signals,
            FeatureFlags flags,
            JobRecorder jobs,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.store = store;
        this.settings = settings;
        this.versions = versions;
        this.signals = signals;
        this.flags = flags;
        this.jobs = jobs;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Draws today's pairs once, at the first startup of the day. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(6)
    public void onStartup() {
        drawIfDue(Instant.now(), true);
    }

    /** Draws once the configured local time has passed and today still has no pairs. */
    @Scheduled(fixedDelayString = "${news-rater.evaluation.check-delay:PT15M}",
            initialDelayString = "${news-rater.monitoring.initial-delay:PT1M}")
    public void poll() {
        drawIfDue(Instant.now(), false);
    }

    private void drawIfDue(Instant now, boolean startup) {
        if (!flags.isMonitoring()) {
            return;
        }
        LocalDate today = LocalDate.ofInstant(now, ZoneId.systemDefault());
        if (!startup && now.atZone(ZoneId.systemDefault()).toLocalTime().isBefore(settings.sampleClock())) {
            return;
        }
        Instant started = Instant.now();
        try {
            Integer drawn = transactions.execute(tx -> draw(today, now));
            if (drawn != null && drawn > 0) {
                log.info("evaluation.sample day={} pairs={}", today, drawn);
            }
            jobs.succeeded(JobRecorder.EVALUATION_SAMPLE, started, drawn == null ? 0 : drawn);
        } catch (RuntimeException ex) {
            log.warn("monitor.job.fail job=EVALUATION_SAMPLE code={}", JobRecorder.code(ex));
            jobs.failed(JobRecorder.EVALUATION_SAMPLE, started, ex);
        }
    }

    /** Draws the day's pairs. Returns 0 when the day already has pairs or nothing can be drawn. */
    int draw(LocalDate day, Instant now) {
        if (!store.pairsOn(day).isEmpty()) {
            return 0;
        }
        int target = dailyPairs();
        Map<String, Integer> wanted = allocate(target);
        Instant since = now.minus(Duration.ofDays(Math.max(1, settings.getWindowDays())));
        Set<String> drawn = store.alreadyDrawn();
        String versionId = versions.currentId();
        int stored = 0;
        for (Map.Entry<String, Integer> stratum : wanted.entrySet()) {
            if (stratum.getValue() <= 0) {
                continue;
            }
            for (EvaluationStore.Draw candidate : candidates(stratum.getKey(), since, stratum.getValue(), drawn, now)) {
                drawn.add(candidate.leftArticleKey() + "-" + candidate.rightArticleKey());
                store.insert(candidate, versionId, day, now);
                stored++;
            }
        }
        return stored;
    }

    /** The administrator's daily pair count, inside the configured range. */
    int dailyPairs() {
        Integer stored = store.setting(EvaluationStore.DAILY_PAIRS);
        int value = stored == null ? settings.getDailyPairs() : stored;
        return Math.max(settings.getMinDailyPairs(), Math.min(settings.getMaxDailyPairs(), value));
    }

    /**
     * How many pairs each stratum contributes. Two thirds representative, split evenly between pairs
     * grouped together and pairs kept apart; the rest targeted. A short stratum stays short: filling it
     * from another one would change what the representative sample represents.
     */
    static Map<String, Integer> allocate(int daily) {
        int representative = (int) Math.round(daily * 2.0 / 3.0);
        int grouped = (representative + 1) / 2;
        int separated = representative - grouped;
        int targeted = Math.max(0, daily - representative);
        int borderline = (targeted + 2) / 3;
        int held = (targeted + 1) / 3;
        int missed = Math.max(0, targeted - borderline - held);
        Map<String, Integer> wanted = new LinkedHashMap<>();
        wanted.put(RANDOM_GROUPED, grouped);
        wanted.put(RANDOM_SEPARATED, separated);
        wanted.put(BORDERLINE, borderline);
        wanted.put(LOW_CONFIDENCE, held);
        wanted.put(POSSIBLE_MISSED_MATCH, missed);
        return wanted;
    }

    private List<EvaluationStore.Draw> candidates(
            String method, Instant since, int wanted, Set<String> drawn, Instant now) {
        Pool pool = switch (method) {
            case RANDOM_GROUPED -> query(GROUPED_SQL, Rates.ts(since), Rates.ts(since));
            case RANDOM_SEPARATED -> query(SEPARATED_SQL, Rates.ts(since));
            case BORDERLINE -> query(BORDERLINE_SQL, Rates.ts(since));
            case LOW_CONFIDENCE -> query(HELD_SQL, Rates.ts(since));
            case POSSIBLE_MISSED_MATCH -> missedPool(now);
            default -> new Pool(0, List.of());
        };
        List<Candidate> fresh = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Candidate candidate : pool.sample()) {
            String key = Math.min(candidate.left, candidate.right) + "-" + Math.max(candidate.left, candidate.right);
            if (candidate.left == candidate.right || drawn.contains(key) || !seen.add(key)) {
                continue;
            }
            fresh.add(candidate);
        }
        long population = Math.max(pool.population(), fresh.size());
        boolean representative = RANDOM_GROUPED.equals(method) || RANDOM_SEPARATED.equals(method);
        boolean predictedSame = RANDOM_GROUPED.equals(method) || BORDERLINE.equals(method);
        List<EvaluationStore.Draw> draws = new ArrayList<>();
        for (Candidate candidate : fresh.subList(0, Math.min(wanted, fresh.size()))) {
            boolean swap = candidate.left > candidate.right;
            long left = swap ? candidate.right : candidate.left;
            long right = swap ? candidate.left : candidate.right;
            draws.add(new EvaluationStore.Draw(
                    left,
                    right,
                    method,
                    representative,
                    population,
                    predictedSame,
                    swap ? candidate.rightEvent : candidate.leftEvent,
                    swap ? candidate.leftEvent : candidate.rightEvent,
                    candidate.cosine,
                    candidate.objectScore));
        }
        return draws;
    }

    /**
     * One stratum. {@code population} is how many pairs the stratum had that day, counted in SQL;
     * {@code sample} is a bounded random draw from it. The population is stored with each pair so the
     * estimator can weigh a day's answers by what they stand for.
     */
    private record Pool(long population, List<Candidate> sample) {
    }

    /** Bounds the random draw. A stratum larger than this is still counted in full. */
    private static final int DRAW_LIMIT = 200;

    /** Two articles the grouping step put in the same story. */
    private static final String GROUPED_SQL = """
            SELECT m1.article_key AS a, m2.article_key AS b, m1.event_key AS left_event, m1.event_key AS right_event,
                   CAST(NULL AS DOUBLE PRECISION) AS cosine, CAST(NULL AS DOUBLE PRECISION) AS object_score
            FROM cluster.fact_membership m1
            JOIN cluster.fact_membership m2
              ON m2.event_key = m1.event_key AND m2.article_key > m1.article_key AND m2.state = 'APPROVED'
            JOIN ingest.dim_article d1 ON d1.article_key = m1.article_key
            JOIN ingest.dim_article d2 ON d2.article_key = m2.article_key
            WHERE m1.state = 'APPROVED' AND m1.event_key IS NOT NULL
              AND (d1.inserted_at >= ? OR d2.inserted_at >= ?)
              AND EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = m1.article_key)
              AND EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = m2.article_key)
            """;

    /** An article and the core of a story the step scored it against and did not add it to. */
    private static final String SEPARATED_SQL = """
            SELECT t.article_key AS a, e.core_article_key AS b, CAST(NULL AS BIGINT) AS left_event,
                   t.event_key AS right_event, t.cosine AS cosine, t.object_score AS object_score
            FROM cluster.fact_trace t
            JOIN cluster.dim_event e ON e.event_key = t.event_key
            JOIN ingest.dim_article d ON d.article_key = t.article_key
            WHERE t.rank_no >= 1 AND t.chosen = FALSE AND t.event_key IS NOT NULL
              AND e.core_article_key <> t.article_key
              AND d.inserted_at >= ?
              AND EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = e.core_article_key)
              AND NOT EXISTS (
                  SELECT 1 FROM cluster.fact_membership m
                  WHERE m.article_key = t.article_key AND m.event_key = t.event_key AND m.state = 'APPROVED')
            """;

    /** A close call: the step added the article with an object score just over its threshold. */
    private static final String BORDERLINE_SQL = """
            SELECT m.article_key AS a, e.core_article_key AS b, m.event_key AS left_event,
                   m.event_key AS right_event, m.cosine AS cosine, m.object_score AS object_score
            FROM cluster.fact_membership m
            JOIN cluster.dim_event e ON e.event_key = m.event_key
            JOIN ingest.dim_article d ON d.article_key = m.article_key
            WHERE m.state = 'APPROVED' AND m.actor = 'cluster' AND m.duplicate_of IS NULL
              AND m.object_score >= 0.8 AND m.object_score < 0.9
              AND e.core_article_key <> m.article_key
              AND d.inserted_at >= ?
              AND EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = e.core_article_key)
            """;

    /** An article the step held for review, against the story it was compared with. */
    private static final String HELD_SQL = """
            SELECT m.article_key AS a, e.core_article_key AS b, CAST(NULL AS BIGINT) AS left_event,
                   m.event_key AS right_event, m.cosine AS cosine, m.object_score AS object_score
            FROM cluster.fact_membership m
            JOIN cluster.dim_event e ON e.event_key = m.event_key
            JOIN ingest.dim_article d ON d.article_key = m.article_key
            WHERE m.state = 'PENDING' AND m.event_key IS NOT NULL
              AND e.core_article_key <> m.article_key
              AND d.inserted_at >= ?
              AND EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = e.core_article_key)
            """;

    private Pool query(String body, Object... args) {
        Long population = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (%s) pool".formatted(body), Long.class, args);
        List<Candidate> sample = jdbc.query(
                "SELECT * FROM (%s) pool ORDER BY RAND() FETCH FIRST %d ROWS ONLY".formatted(body, DRAW_LIMIT),
                (rs, row) -> new Candidate(
                        rs.getLong("a"),
                        rs.getLong("b"),
                        Rates.nullableLong(rs, "left_event"),
                        Rates.nullableLong(rs, "right_event"),
                        Rates.nullableDouble(rs, "cosine"),
                        Rates.nullableDouble(rs, "object_score")),
                args);
        return new Pool(population == null ? sample.size() : population, sample);
    }

    /** The cores of two stories that look like they cover the same event. */
    private Pool missedPool(Instant now) {
        List<GroupingSignals.Duplicate> pairs = signals.possibleDuplicates(now);
        if (pairs.isEmpty()) {
            return new Pool(0, List.of());
        }
        Map<Long, Long> cores = new java.util.HashMap<>();
        jdbc.query("""
                SELECT e.event_key, e.core_article_key
                FROM cluster.dim_event e
                WHERE EXISTS (SELECT 1 FROM cluster.fact_feature f WHERE f.article_key = e.core_article_key)
                """, rs -> {
            cores.put(rs.getLong("event_key"), rs.getLong("core_article_key"));
        });
        List<Candidate> candidates = new ArrayList<>();
        for (GroupingSignals.Duplicate pair : pairs) {
            Long left = cores.get(pair.firstEvent());
            Long right = cores.get(pair.secondEvent());
            if (left != null && right != null) {
                candidates.add(new Candidate(left, right, pair.firstEvent(), pair.secondEvent(), null, null));
            }
        }
        java.util.Collections.shuffle(candidates);
        return new Pool(candidates.size(), candidates);
    }

    private record Candidate(
            long left, long right, Long leftEvent, Long rightEvent, Double cosine, Double objectScore) {
    }
}
