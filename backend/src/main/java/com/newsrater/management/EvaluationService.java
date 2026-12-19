package com.newsrater.management;

import com.newsrater.dto.ManagementAccuracyDto;
import com.newsrater.dto.ManagementEstimateDto;
import com.newsrater.dto.ManagementEvaluationBatchDto;
import com.newsrater.dto.ManagementEvaluationLabelRequest;
import com.newsrater.dto.ManagementEvaluationLabelResultDto;
import com.newsrater.dto.ManagementEvaluationPairDto;
import com.newsrater.dto.ManagementEvaluationSettingsDto;
import com.newsrater.dto.ManagementEvaluationSettingsRequest;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementRateDto;
import com.newsrater.dto.ManagementReviewSideDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The daily accuracy review and the numbers that come out of it. Accuracy is computed from
 * administrator answers only. A similarity score is never read as accuracy, an unreviewed decision is
 * never counted as correct, and "I'm not sure" and "Skip" are stored and excluded. Below the configured minimum
 * number of answers per stratum every value is null and the page asks for more reviews.
 *
 * <p>Answering a pair is monitoring data, not a change to the website, so it stays available while
 * read-only mode is on. Nothing here changes how articles are grouped.
 */
@Service
public class EvaluationService {

    static final String ROLLING = "ROLLING";
    static final String BENCHMARK = "BENCHMARK";

    private final JdbcTemplate jdbc;
    private final EvaluationStore store;
    private final EvaluationSampler sampler;
    private final EvaluationSettings settings;
    private final ManagementIndex index;
    private final BiasDistributionService bias;
    private final CorrectionStats corrections;

    public EvaluationService(
            JdbcTemplate jdbc,
            EvaluationStore store,
            EvaluationSampler sampler,
            EvaluationSettings settings,
            ManagementIndex index,
            BiasDistributionService bias,
            CorrectionStats corrections) {
        this.jdbc = jdbc;
        this.store = store;
        this.sampler = sampler;
        this.settings = settings;
        this.index = index;
        this.bias = bias;
        this.corrections = corrections;
    }

    /** Today's pairs. Reading never draws: the sampler owns that, on its own schedule. */
    public ManagementEvaluationBatchDto today() {
        LocalDate day = LocalDate.now(ZoneId.systemDefault());
        int target = sampler.dailyPairs();
        List<EvaluationStore.Pair> pairs = store.pairsOn(day);
        if (pairs.isEmpty()) {
            return new ManagementEvaluationBatchDto(
                    day.toString(), anythingToReview() ? "NOT_READY" : "NO_DATA", target, 0, target,
                    0, 0, 0, 0, List.of());
        }
        Map<Long, EvaluationStore.Label> labels = store.currentLabels(pairs.stream()
                .map(EvaluationStore.Pair::pairKey).toList());
        Map<Long, ManagementReviewSideDto> sides = sides(pairs);
        List<ManagementEvaluationPairDto> items = new ArrayList<>(pairs.size());
        int answered = 0;
        for (EvaluationStore.Pair pair : pairs) {
            EvaluationStore.Label label = labels.get(pair.pairKey());
            if (label != null) {
                answered++;
            }
            items.add(dto(pair, label, sides));
        }
        int[] tally = tally(pairs, labels);
        return new ManagementEvaluationBatchDto(
                day.toString(), "READY", target, answered, Math.max(0, pairs.size() - answered),
                tally[0], tally[1], tally[2], tally[3], List.copyOf(items));
    }

    /**
     * Today's sample only. matched and differed are SAME or DIFFERENT answers compared with the
     * prediction stored on the pair. Unsure and skip are counted apart. Nothing here is an accuracy
     * estimate.
     */
    static int[] tally(List<EvaluationStore.Pair> pairs, Map<Long, EvaluationStore.Label> labels) {
        int matched = 0;
        int differed = 0;
        int unsure = 0;
        int skipped = 0;
        for (EvaluationStore.Pair pair : pairs) {
            EvaluationStore.Label label = labels.get(pair.pairKey());
            if (label == null) {
                continue;
            }
            switch (label.answer()) {
                case EvaluationStore.NOT_SURE -> unsure++;
                case EvaluationStore.SKIP -> skipped++;
                case EvaluationStore.SAME -> {
                    if (pair.predictedSame()) {
                        matched++;
                    } else {
                        differed++;
                    }
                }
                case EvaluationStore.DIFFERENT -> {
                    if (pair.predictedSame()) {
                        differed++;
                    } else {
                        matched++;
                    }
                }
                default -> {
                }
            }
        }
        return new int[] {matched, differed, unsure, skipped};
    }

    /**
     * Specific pairs with their answers, for the version comparison. An answered pair reveals the
     * prediction it was stored with; an unanswered one still hides it.
     */
    public List<ManagementEvaluationPairDto> pairs(List<Long> pairKeys) {
        List<EvaluationStore.Pair> pairs = new ArrayList<>(pairKeys.size());
        for (Long pairKey : pairKeys) {
            EvaluationStore.Pair pair = store.pair(pairKey);
            if (pair != null) {
                pairs.add(pair);
            }
        }
        if (pairs.isEmpty()) {
            return List.of();
        }
        Map<Long, EvaluationStore.Label> labels = store.currentLabels(pairs.stream()
                .map(EvaluationStore.Pair::pairKey).toList());
        Map<Long, ManagementReviewSideDto> sides = sides(pairs);
        List<ManagementEvaluationPairDto> items = new ArrayList<>(pairs.size());
        for (EvaluationStore.Pair pair : pairs) {
            items.add(dto(pair, labels.get(pair.pairKey()), sides));
        }
        return List.copyOf(items);
    }

    /** True when the corpus has anything a pair could be drawn from. */
    private boolean anythingToReview() {
        Long grouped = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cluster.fact_membership
                WHERE event_key IS NOT NULL AND state IN ('APPROVED', 'PENDING')
                """, Long.class);
        return grouped != null && grouped > 1;
    }

    /**
     * Stores one answer. A second answer for the same pair supersedes the first; both stay, and the
     * prediction stored with each answer is the one that was current when the pair was drawn.
     */
    public ManagementEvaluationLabelResultDto label(
            long pairId, ManagementEvaluationLabelRequest request, String reviewer) {
        String answer = request == null || request.answer() == null ? null : request.answer().trim();
        if (answer == null || !List.of(
                EvaluationStore.SAME, EvaluationStore.DIFFERENT, EvaluationStore.NOT_SURE, EvaluationStore.SKIP)
                .contains(answer)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown answer.");
        }
        EvaluationStore.Pair pair = store.pair(pairId);
        if (pair == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pair not found");
        }
        store.label(pair, answer, reviewer, Instant.now());
        store.fillBenchmark(settings.getBenchmarkSize(), Instant.now());
        LocalDate day = LocalDate.now(ZoneId.systemDefault());
        List<EvaluationStore.Pair> pairs = store.pairsOn(day);
        Map<Long, EvaluationStore.Label> labels = store.currentLabels(pairs.stream()
                .map(EvaluationStore.Pair::pairKey).toList());
        int remaining = 0;
        for (EvaluationStore.Pair candidate : pairs) {
            if (!labels.containsKey(candidate.pairKey())) {
                remaining++;
            }
        }
        return new ManagementEvaluationLabelResultDto(
                pairId, answer, pair.predictedSame(), pair.cosine(), remaining);
    }

    public ManagementEvaluationSettingsDto settings() {
        return new ManagementEvaluationSettingsDto(
                sampler.dailyPairs(),
                settings.getMinDailyPairs(),
                settings.getMaxDailyPairs(),
                settings.getMinReviews(),
                settings.getBenchmarkSize(),
                store.benchmarkCount(),
                Rates.iso(store.benchmarkFrozenAt(settings.getBenchmarkSize())));
    }

    /** The daily pair count. Monitoring data, so it is allowed while read-only mode is on. */
    @Transactional
    public ManagementEvaluationSettingsDto updateSettings(
            ManagementEvaluationSettingsRequest request, String actor) {
        int value = request == null ? 0 : request.dailyPairs();
        if (value < settings.getMinDailyPairs() || value > settings.getMaxDailyPairs()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pairs a day must be between "
                    + settings.getMinDailyPairs() + " and " + settings.getMaxDailyPairs() + ".");
        }
        store.saveSetting(EvaluationStore.DAILY_PAIRS, value, actor, Instant.now());
        return settings();
    }

    /**
     * Answered representative pairs in a window: the only input to precision and recall. "I'm not sure"
     * and targeted pairs are not in this list, so a hard example can never move reported accuracy.
     */
    List<EvaluationEstimator.Answer> representativeAnswers(Instant from, Instant to) {
        return store.representativeAnswers(from, to);
    }

    /**
     * Verified accuracy for one dataset. ROLLING reads the answers given inside the window; BENCHMARK
     * reads the frozen set, which compares algorithm versions with each other and is not live accuracy.
     */
    public ManagementAccuracyDto accuracy(String dataset, Instant from, Instant to, String bucketSize) {
        boolean benchmark = BENCHMARK.equals(dataset);
        List<EvaluationEstimator.Answer> answers = benchmark
                ? store.benchmarkAnswers()
                : store.representativeAnswers(from, to);
        int minimum = settings.getMinReviews();
        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(answers, minimum);
        long[] counts = benchmark
                ? new long[] {answers.size(), 0, 0, 0}
                : store.answerCounts(from, to);
        ManagementRateDto storiesCorrected = corrections.storiesCorrected(from, to);
        return new ManagementAccuracyDto(
                benchmark ? BENCHMARK : ROLLING,
                counts[0],
                counts[1],
                counts[2],
                counts[3],
                minimum,
                estimates.precision(),
                estimates.recall(),
                estimates.f1(),
                estimates.incorrectMerges(),
                estimates.incorrectSplits(),
                storiesCorrected,
                corrections.correctionActions(from, to),
                benchmark ? List.of() : series(from, to, bucketSize, true),
                benchmark ? List.of() : series(from, to, bucketSize, false));
    }

    /**
     * One accuracy point per day that reached the minimum on its own. A day with fewer answers has no
     * point at all: the chart draws a gap rather than a number nobody can stand behind.
     */
    private List<ManagementPointDto> series(Instant from, Instant to, String bucketSize, boolean precision) {
        if (!MonitoringStore.DAY.equals(bucketSize)) {
            return List.of();
        }
        List<ManagementPointDto> points = new ArrayList<>();
        for (Map.Entry<LocalDate, List<EvaluationEstimator.Answer>> day : store.answersByDay(from, to).entrySet()) {
            EvaluationEstimator.Estimates estimates =
                    EvaluationEstimator.estimate(day.getValue(), settings.getMinReviews());
            ManagementEstimateDto estimate = precision ? estimates.precision() : estimates.recall();
            if (estimate.enoughData()) {
                points.add(new ManagementPointDto(
                        Rates.iso(day.getKey().atStartOfDay(ZoneId.systemDefault()).toInstant()),
                        estimate.value(),
                        estimate.numerator(),
                        estimate.denominator(),
                        false));
            }
        }
        return List.copyOf(points);
    }

    /** Both sides of a pair, with the news source and its lean. The prediction is not included here. */
    private Map<Long, ManagementReviewSideDto> sides(List<EvaluationStore.Pair> pairs) {
        List<Long> keys = new ArrayList<>();
        for (EvaluationStore.Pair pair : pairs) {
            keys.add(pair.leftArticleKey());
            keys.add(pair.rightArticleKey());
        }
        Map<Long, ManagementReviewSideDto> sides = new HashMap<>();
        if (keys.isEmpty()) {
            return sides;
        }
        ManagementIndex.Snapshot snapshot = index.snapshot();
        for (List<Long> chunk : StoryMembers.chunks(keys)) {
            jdbc.query("""
                    SELECT a.article_key, a.canonical_url, COALESCE(p.name, a.publisher_code) AS source_name,
                           COALESCE(fa.headline, f.headline) AS headline,
                           COALESCE(f.published_at, fa.published_at) AS published_at
                    FROM ingest.dim_article a
                    LEFT JOIN ingest.fact_article fa ON fa.article_key = a.article_key
                    LEFT JOIN cluster.fact_feature f ON f.article_key = a.article_key
                    LEFT JOIN ingest.dim_publisher p ON p.publisher_code = a.publisher_code AND p.is_current = TRUE
                    WHERE a.article_key IN (%s)
                    """.formatted(StoryMembers.marks(chunk.size())), rs -> {
                long articleKey = rs.getLong("article_key");
                String url = rs.getString("canonical_url");
                String headline = rs.getString("headline");
                Article article = snapshot.articleFor(url, headline);
                Bias lean = bias.countedBias(article, snapshot.proposals());
                sides.put(articleKey, new ManagementReviewSideDto(
                        "ARTICLE",
                        articleKey,
                        null,
                        headline == null ? "" : headline,
                        rs.getString("source_name"),
                        Rates.iso(Rates.instant(rs, "published_at")),
                        lean == null ? null : lean.name(),
                        url,
                        null));
            }, chunk.toArray());
        }
        return sides;
    }

    /** The algorithm's decision stays hidden until the pair is answered, so it cannot steer the answer. */
    private static ManagementEvaluationPairDto dto(
            EvaluationStore.Pair pair, EvaluationStore.Label label, Map<Long, ManagementReviewSideDto> sides) {
        boolean answered = label != null;
        return new ManagementEvaluationPairDto(
                pair.pairKey(),
                sides.get(pair.leftArticleKey()),
                sides.get(pair.rightArticleKey()),
                pair.samplingMethod(),
                pair.representative(),
                answered ? label.answer() : null,
                answered ? Rates.iso(label.labeledAt()) : null,
                answered ? pair.predictedSame() : null,
                answered ? pair.cosine() : null,
                answered ? pair.algorithmVersion() : null);
    }
}
