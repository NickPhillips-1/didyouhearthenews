package com.newsrater.management;

import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementActivityItemDto;
import com.newsrater.dto.ManagementAttentionDto;
import com.newsrater.dto.ManagementDashboardDto;
import com.newsrater.dto.ManagementGroupingSummaryDto;
import com.newsrater.dto.ManagementHealthDto;
import com.newsrater.dto.ManagementLiveCountsDto;
import com.newsrater.dto.ManagementMetricDto;
import com.newsrater.dto.ManagementProcessDto;
import com.newsrater.dto.ManagementRateDto;
import com.newsrater.dto.ManagementSiteDto;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The Overview page: what is on the website, what needs attention, the whole-site coverage bar, the
 * grouping summary, and the newest activity. Every count comes from the same rule the page it links to
 * uses, so a number here and the filtered page below it agree. Reads only.
 *
 * <p>The summary compares the current window with the window of the same length before it, because no
 * history of past story sizes was ever recorded. A metric whose sample is below the configured minimum
 * reports {@code MORE_DATA_NEEDED} rather than a comparison, and accuracy stays null until the
 * evaluation set has enough answers.
 */
@Service
public class ManagementDashboardService {

    private final ManagementIndex index;
    private final ManagementSourceService sources;
    private final ManagementActivityService activity;
    private final ManagementHealthService health;
    private final GroupingSignals signals;
    private final CorrectionStats corrections;
    private final FeatureFlags flags;
    private final MonitoringSettings monitoring;
    private final EvaluationSettings evaluation;
    private final JdbcTemplate jdbc;

    public ManagementDashboardService(
            ManagementIndex index,
            ManagementSourceService sources,
            ManagementActivityService activity,
            ManagementHealthService health,
            GroupingSignals signals,
            CorrectionStats corrections,
            FeatureFlags flags,
            MonitoringSettings monitoring,
            EvaluationSettings evaluation,
            JdbcTemplate jdbc) {
        this.index = index;
        this.sources = sources;
        this.activity = activity;
        this.health = health;
        this.signals = signals;
        this.corrections = corrections;
        this.flags = flags;
        this.monitoring = monitoring;
        this.evaluation = evaluation;
        this.jdbc = jdbc;
    }

    public ManagementDashboardDto dashboard() {
        Instant now = Instant.now();
        ManagementIndex.Snapshot snapshot = index.snapshot();
        List<ManagementSourceService.Publisher> publishers = sources.publishers(now);
        ManagementHealthDto processes = health.health();
        List<ManagementActivityItemDto> recent = activity.feed(null, null, null, null, null, 10).items();
        return new ManagementDashboardDto(
                Rates.iso(now),
                !flags.isManagementWrites(),
                site(snapshot, publishers, now),
                attention(snapshot, publishers, processes, now),
                snapshot.siteCoverage(),
                grouping(snapshot, now),
                recent);
    }

    public ManagementLiveCountsDto counts() {
        Instant now = Instant.now();
        ManagementIndex.Snapshot snapshot = index.snapshot();
        long published = 0;
        long publishedArticles = 0;
        for (ManagementIndex.Entry entry : snapshot.entries()) {
            if (entry.published()) {
                published++;
                publishedArticles += entry.articleCount();
            }
        }
        Members members = members();
        return new ManagementLiveCountsDto(
                Rates.iso(now),
                members.waiting,
                attention(snapshot, sources.publishers(now), health.health(), now).size(),
                published,
                publishedArticles,
                count("SELECT COUNT(*) FROM ingest.dim_article"),
                openAlerts());
    }

    private ManagementSiteDto site(
            ManagementIndex.Snapshot snapshot, List<ManagementSourceService.Publisher> publishers, Instant now) {
        long published = 0;
        long hidden = 0;
        long unpublished = 0;
        long single = 0;
        long multi = 0;
        long multiSource = 0;
        long publishedArticles = 0;
        for (ManagementIndex.Entry entry : snapshot.entries()) {
            switch (entry.status()) {
                case "PUBLISHED" -> {
                    published++;
                    publishedArticles += entry.articleCount();
                }
                case "HIDDEN" -> hidden++;
                default -> unpublished++;
            }
            if (entry.published() && entry.articleCount() == 1) {
                single++;
            }
            if (entry.published() && entry.articleCount() >= 2) {
                multi++;
            }
            if (entry.published() && entry.sourceCount() >= 2) {
                multiSource++;
            }
        }
        long[] collected = jdbc.queryForObject("""
                SELECT COUNT(*) AS seen, COUNT(CASE WHEN inserted_at >= ? THEN 1 END) AS recent
                FROM ingest.dim_article
                """, (rs, row) -> new long[] {rs.getLong("seen"), rs.getLong("recent")},
                Rates.ts(now.minus(Duration.ofHours(24))));
        Members members = members();
        long approved = publishers.stream().filter(publisher -> "APPROVED".equals(publisher.approval())).count();
        long active = publishers.stream().filter(publisher -> publisher.collecting() && publisher.recent > 0).count();
        return new ManagementSiteDto(
                published,
                publishedArticles,
                hidden,
                unpublished,
                single,
                multi,
                multiSource,
                collected == null ? 0 : collected[0],
                collected == null ? 0 : collected[1],
                members.grouped,
                members.waiting,
                members.leftOut,
                publishers.size(),
                approved,
                active);
    }

    /**
     * Article states, kept apart the way docs/management.md defines them: grouped is an approved
     * membership, waiting is a held one, and left out covers rejected and unpublishable rows. A
     * membership count is never reported as a published-article count.
     */
    private Members members() {
        Members members = new Members();
        jdbc.query("SELECT state, COUNT(*) AS n FROM cluster.fact_membership GROUP BY state", rs -> {
            long n = rs.getLong("n");
            switch (rs.getString("state")) {
                case "APPROVED" -> members.grouped += n;
                case "PENDING" -> members.waiting += n;
                default -> members.leftOut += n;
            }
        });
        return members;
    }

    private List<ManagementAttentionDto> attention(
            ManagementIndex.Snapshot snapshot,
            List<ManagementSourceService.Publisher> publishers,
            ManagementHealthDto processes,
            Instant now) {
        List<ManagementAttentionDto> items = new ArrayList<>();

        List<GroupingSignals.Mistake> mistakes = signals.possibleMistakes();
        if (!mistakes.isEmpty()) {
            List<String> refs = new ArrayList<>();
            Instant since = null;
            for (GroupingSignals.Mistake mistake : mistakes) {
                since = oldest(since, mistake.flaggedAt());
                ManagementIndex.Entry entry = snapshot.byEvent(mistake.eventKey());
                if (entry != null && refs.size() < 3 && !refs.contains(entry.ref())) {
                    refs.add(entry.ref());
                }
            }
            items.add(new ManagementAttentionDto("POSSIBLE_WRONG_GROUPING", "WARNING", mistakes.size(),
                    Rates.iso(since), List.copyOf(refs), "STORIES", "possible_mistakes"));
        }

        List<GroupingSignals.Duplicate> duplicates = signals.possibleDuplicates(now);
        if (!duplicates.isEmpty()) {
            List<String> refs = new ArrayList<>();
            Instant since = null;
            for (GroupingSignals.Duplicate pair : duplicates) {
                since = oldest(since, pair.flaggedAt());
                ManagementIndex.Entry entry = snapshot.byEvent(pair.firstEvent());
                if (entry != null && refs.size() < 3 && !refs.contains(entry.ref())) {
                    refs.add(entry.ref());
                }
            }
            items.add(new ManagementAttentionDto("SIMILAR_STORIES", "INFO", duplicates.size(), Rates.iso(since),
                    List.copyOf(refs), "NEEDS_REVIEW", "POSSIBLE_DUPLICATES"));
        }

        Held held = held();
        if (held.count > 0) {
            boolean old = held.oldest != null && held.oldest.isBefore(now.minus(Duration.ofHours(24)));
            List<String> refs = new ArrayList<>();
            for (Long eventKey : held.events) {
                ManagementIndex.Entry entry = snapshot.byEvent(eventKey);
                if (entry != null && refs.size() < 3 && !refs.contains(entry.ref())) {
                    refs.add(entry.ref());
                }
            }
            items.add(new ManagementAttentionDto("ARTICLES_WAITING", old ? "WARNING" : "INFO", held.count,
                    Rates.iso(held.oldest), List.copyOf(refs), "NEEDS_REVIEW", "MAY_BELONG_TOGETHER"));
        }

        List<ManagementSourceService.Publisher> awaiting = publishers.stream()
                .filter(publisher -> "WAITING".equals(publisher.approval()))
                .toList();
        if (!awaiting.isEmpty()) {
            items.add(new ManagementAttentionDto("SOURCES_WAITING_FOR_APPROVAL", "INFO", awaiting.size(),
                    Rates.iso(awaiting.stream().map(publisher -> publisher.since).filter(java.util.Objects::nonNull)
                            .min(Comparator.naturalOrder()).orElse(null)),
                    codes(awaiting), "NEWS_SOURCES", "waiting"));
        }

        List<ManagementSourceService.Publisher> unrated = publishers.stream()
                .filter(publisher -> publisher.collecting() && publisher.lean == null)
                .toList();
        if (!unrated.isEmpty()) {
            items.add(new ManagementAttentionDto("UNRATED_SOURCES", "INFO", unrated.size(),
                    Rates.iso(unrated.stream().map(publisher -> publisher.firstArticle)
                            .filter(java.util.Objects::nonNull).min(Comparator.naturalOrder()).orElse(null)),
                    codes(unrated), "NEWS_SOURCES", "unrated"));
        }

        List<ManagementSourceService.Publisher> paired = publishers.stream()
                .filter(publisher -> !publisher.duplicates.isEmpty())
                .toList();
        if (!paired.isEmpty()) {
            items.add(new ManagementAttentionDto("DUPLICATE_SOURCES", "WARNING", paired.size(), null,
                    codes(paired), "NEWS_SOURCES", "all"));
        }

        List<ManagementSourceService.Publisher> collecting = publishers.stream()
                .filter(ManagementSourceService.Publisher::collecting)
                .toList();
        List<ManagementSourceService.Publisher> failing = collecting.stream()
                .filter(publisher -> "FAILING".equals(publisher.health))
                .toList();
        if (!failing.isEmpty()) {
            boolean half = failing.size() * 2 >= collecting.size();
            items.add(new ManagementAttentionDto("COLLECTION_FAILING", half ? "CRITICAL" : "WARNING", failing.size(),
                    null, codes(failing), "SYSTEM_HEALTH", null));
        }

        String grouping = status(processes, "GROUPING");
        if ("FAILED".equals(grouping)) {
            items.add(new ManagementAttentionDto("GROUPING_FAILING", "CRITICAL", 1, null, List.of(),
                    "SYSTEM_HEALTH", null));
        } else if ("DELAYED".equals(grouping)) {
            long waiting = processes.processes().stream()
                    .filter(process -> "GROUPING".equals(process.code()))
                    .map(ManagementProcessDto::waiting)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(0L);
            items.add(new ManagementAttentionDto("GROUPING_DELAYED", "WARNING", waiting, null, List.of(),
                    "SYSTEM_HEALTH", null));
        }

        if ("FAILED".equals(status(processes, "PUBLISHING"))) {
            items.add(new ManagementAttentionDto("PUBLISHING_FAILING", "CRITICAL", 1, null, List.of(),
                    "SYSTEM_HEALTH", null));
        }

        for (Alert alert : openAlertRows()) {
            items.add(new ManagementAttentionDto("PERFORMANCE_CHANGE",
                    "NEEDS_ATTENTION".equals(alert.status) ? "WARNING" : "INFO", 1, Rates.iso(alert.startedAt),
                    alert.metric == null ? List.of() : List.of(alert.metric), "ALGORITHM_PERFORMANCE", null));
        }
        return List.copyOf(items);
    }

    private ManagementGroupingSummaryDto grouping(ManagementIndex.Snapshot snapshot, Instant now) {
        Duration window = Duration.ofDays(Math.max(1, monitoring.getCurrentDays()));
        Instant to = now;
        Instant from = to.minus(window);
        Instant baselineTo = from;
        Instant baselineFrom = baselineTo.minus(window);

        Cohort current = cohort(snapshot, from, to);
        Cohort baseline = cohort(snapshot, baselineFrom, baselineTo);
        ManagementRateDto correctedNow = corrections.storiesCorrected(from, to);
        ManagementRateDto correctedBefore = corrections.storiesCorrected(baselineFrom, baselineTo);

        List<ManagementMetricDto> metrics = new ArrayList<>();
        metrics.add(metric("single_article_share", "RATIO",
                Rates.ratio(current.single, current.stories), current.single, current.stories,
                Rates.ratio(baseline.single, baseline.stories), baseline.single, baseline.stories,
                monitoring.getMinCohortStories()));
        metrics.add(metric("average_story_size", "ARTICLES",
                Rates.ratio(current.articles, current.stories), current.articles, current.stories,
                Rates.ratio(baseline.articles, baseline.stories), baseline.articles, baseline.stories,
                monitoring.getMinCohortStories()));
        metrics.add(metric("stories_corrected", "RATIO",
                correctedNow.ratio(), correctedNow.numerator(), correctedNow.denominator(),
                correctedBefore.ratio(), correctedBefore.numerator(), correctedBefore.denominator(),
                monitoring.getDrift().getCorrectionMinStories()));

        List<EvaluationEstimator.Answer> answers = answers(from, to);
        EvaluationEstimator.Estimates estimates =
                EvaluationEstimator.estimate(answers, evaluation.getMinReviews());
        return new ManagementGroupingSummaryDto(
                overallStatus(metrics),
                answers.size(),
                estimates.precision(),
                estimates.recall(),
                estimates.f1(),
                List.copyOf(metrics),
                Rates.iso(from),
                Rates.iso(to),
                Rates.iso(baselineFrom),
                Rates.iso(baselineTo));
    }

    /**
     * A metric's status on the Overview comes from the open monitoring alert for that metric, because
     * the sustained-day rule needs the daily points the monitoring job writes. Without enough sample it
     * says so instead of comparing.
     */
    private ManagementMetricDto metric(
            String code,
            String unit,
            Double current,
            long currentNumerator,
            long currentSample,
            Double baseline,
            long baselineNumerator,
            long baselineSample,
            int minimum) {
        Double change = current == null || baseline == null ? null : Rates.finite(current - baseline);
        String direction = change == null ? null : change > 0 ? "UP" : change < 0 ? "DOWN" : "FLAT";
        String status;
        if (currentSample < minimum || baselineSample < minimum) {
            status = "MORE_DATA_NEEDED";
        } else {
            status = alertStatus(code);
        }
        return new ManagementMetricDto(
                code,
                "GROUPING",
                unit,
                true,
                null,
                current,
                currentNumerator,
                currentSample,
                baseline,
                baselineNumerator,
                baselineSample,
                change,
                direction,
                status,
                List.of());
    }

    private static String overallStatus(List<ManagementMetricDto> metrics) {
        String worst = "NORMAL";
        for (ManagementMetricDto metric : metrics) {
            if ("NEEDS_ATTENTION".equals(metric.status())) {
                return "NEEDS_ATTENTION";
            }
            if ("WORTH_CHECKING".equals(metric.status())) {
                worst = "WORTH_CHECKING";
            } else if ("MORE_DATA_NEEDED".equals(metric.status()) && "NORMAL".equals(worst)) {
                worst = "MORE_DATA_NEEDED";
            }
        }
        return worst;
    }

    /** Published stories created in the window, with their public article counts. */
    private static Cohort cohort(ManagementIndex.Snapshot snapshot, Instant from, Instant to) {
        Cohort cohort = new Cohort();
        for (ManagementIndex.Entry entry : snapshot.entries()) {
            if (!entry.published() || entry.createdAt() == null
                    || entry.createdAt().isBefore(from) || !entry.createdAt().isBefore(to)) {
                continue;
            }
            cohort.stories++;
            cohort.articles += entry.articleCount();
            if (entry.articleCount() == 1) {
                cohort.single++;
            }
        }
        return cohort;
    }

    /** Answered representative pairs in the window. "I'm not sure" never reaches the estimate. */
    private List<EvaluationEstimator.Answer> answers(Instant from, Instant to) {
        return jdbc.query("""
                SELECT p.sampled_on, l.sampling_method, p.stratum_population, l.answer
                FROM cluster.fact_evaluation_label l
                JOIN cluster.fact_evaluation_pair p ON p.pair_key = l.pair_key
                WHERE l.superseded_by IS NULL
                  AND l.answer <> 'NOT_SURE'
                  AND p.representative = TRUE
                  AND l.labeled_at >= ? AND l.labeled_at < ?
                """, (rs, row) -> new EvaluationEstimator.Answer(
                rs.getObject("sampled_on", LocalDate.class),
                rs.getString("sampling_method"),
                rs.getLong("stratum_population"),
                "SAME".equals(rs.getString("answer"))), Rates.ts(from), Rates.ts(to));
    }

    private Held held() {
        Held held = new Held();
        jdbc.query("""
                SELECT m.event_key, COUNT(*) AS n, MIN(a.inserted_at) AS first_at
                FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE m.state = 'PENDING' AND m.event_key IS NOT NULL
                GROUP BY m.event_key
                ORDER BY MIN(a.inserted_at)
                """, rs -> {
            held.count += rs.getLong("n");
            held.oldest = oldest(held.oldest, Rates.instant(rs, "first_at"));
            if (held.events.size() < 3) {
                held.events.add(rs.getLong("event_key"));
            }
        });
        return held;
    }

    private String alertStatus(String metric) {
        Map<String, String> open = new HashMap<>();
        for (Alert alert : openAlertRows()) {
            open.put(alert.metric, alert.status);
        }
        String status = open.get(metric);
        return status == null ? "NORMAL" : status;
    }

    private List<Alert> openAlertRows() {
        return jdbc.query("""
                SELECT metric_code, status, started_at FROM cluster.fact_monitor_alert
                WHERE cleared_at IS NULL
                ORDER BY started_at DESC, alert_key DESC
                FETCH FIRST 10 ROWS ONLY
                """, (rs, row) -> new Alert(rs.getString("metric_code"), rs.getString("status"),
                Rates.instant(rs, "started_at")));
    }

    private long openAlerts() {
        return count("SELECT COUNT(*) FROM cluster.fact_monitor_alert WHERE cleared_at IS NULL");
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    private static List<String> codes(List<ManagementSourceService.Publisher> publishers) {
        return publishers.stream().limit(3).map(publisher -> publisher.code).toList();
    }

    private static String status(ManagementHealthDto health, String code) {
        return health.processes().stream()
                .filter(process -> code.equals(process.code()))
                .map(ManagementProcessDto::status)
                .findFirst()
                .orElse("WAITING_FOR_DATA");
    }

    private static Instant oldest(Instant left, Instant right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isBefore(right) ? left : right;
    }

    private static final class Members {
        long grouped;
        long waiting;
        long leftOut;
    }

    private static final class Cohort {
        long stories;
        long articles;
        long single;
    }

    private static final class Held {
        long count;
        Instant oldest;
        final List<Long> events = new ArrayList<>();
    }

    private record Alert(String metric, String status, Instant startedAt) {
    }
}
