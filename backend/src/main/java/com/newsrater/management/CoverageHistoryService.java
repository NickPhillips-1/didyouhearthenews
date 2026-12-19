package com.newsrater.management;

import com.newsrater.dto.ManagementCoverageDeltaDto;
import com.newsrater.dto.ManagementCoverageHistoryDto;
import com.newsrater.dto.ManagementCoverageHistoryPointDto;
import com.newsrater.dto.ManagementCoveragePreciseDto;
import com.newsrater.dto.ManagementCoverageSourceDto;
import com.newsrater.dto.ManagementCoverageShareDto;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Coverage over time from {@code cluster.fact_distribution}. Those rows are the ratings in effect when
 * they were written. This service does not rebuild them with today's ratings. Unique news sources were
 * not stored on the snapshot, so that metric is not invented.
 */
@Service
public class CoverageHistoryService {

    static final String NOT_RECORDED = "NOT_RECORDED";
    static final String NOT_ENOUGH = "NOT_ENOUGH_DATA";

    private final JdbcTemplate jdbc;
    private final ManagementIndex index;
    private final BiasDistributionService bias;

    public CoverageHistoryService(JdbcTemplate jdbc, ManagementIndex index, BiasDistributionService bias) {
        this.jdbc = jdbc;
        this.index = index;
        this.bias = bias;
    }

    public ManagementCoverageHistoryDto history(String metric, String range, String basis, String view, String base) {
        String chosenMetric = metric == null || metric.isBlank() ? "distribution" : metric;
        String chosenRange = range == null || range.isBlank() ? "1m" : range;
        String chosenBasis = basis == null || basis.isBlank() ? "recorded" : basis;
        String chosenView = view == null || view.isBlank() ? "by_article" : view;
        String chosenBase = base == null || base.isBlank() ? "rated" : base;
        if (!known(chosenMetric, "distribution", "volume", "sources", "completeness")
                || !known(chosenRange, "1d", "1w", "1m", "3m", "1y", "all")
                || !known(chosenBasis, "recorded", "current_ratings")
                || !known(chosenView, "by_article", "by_source", "by_story")
                || !known(chosenBase, "rated", "all")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown coverage history query.");
        }
        if ("current_ratings".equals(chosenBasis)) {
            return live(chosenMetric, chosenRange, chosenView, chosenBase);
        }
        if ("sources".equals(chosenMetric) || "by_source".equals(chosenView)) {
            return empty(chosenMetric, chosenRange, chosenBasis, chosenView, chosenBase, NOT_RECORDED, false);
        }
        Instant now = Instant.now();
        Instant from = start(chosenRange, now);
        List<CoverageHistory.Shot> baseline;
        List<CoverageHistory.Shot> events;
        try {
            baseline = from == null ? List.of() : before(from);
            events = from == null ? allShots() : between(from, now);
        } catch (DataAccessException ex) {
            return published(chosenMetric, chosenRange, chosenView, chosenBase, now);
        }
        if (baseline.isEmpty() && events.isEmpty()) {
            return published(chosenMetric, chosenRange, chosenView, chosenBase, now);
        }
        List<Instant> buckets = buckets(chosenRange, now, earliest(baseline, events));
        List<ManagementCoverageHistoryPointDto> points =
                CoverageHistory.series(baseline, events, buckets, chosenView, chosenBase, chosenMetric);
        boolean any = points.stream().anyMatch(point -> point.sample() > 0);
        if (!any && "distribution".equals(chosenMetric) && "by_article".equals(chosenView)) {
            return published(chosenMetric, chosenRange, chosenView, chosenBase, now);
        }
        List<ManagementCoverageDeltaDto> change = any ? CoverageHistory.change(points, chosenMetric) : List.of();
        return new ManagementCoverageHistoryDto(
                chosenMetric, chosenRange, chosenBasis, chosenView, chosenBase, CoverageShares.METHOD,
                false, any ? null : NOT_ENOUGH, points, change);
    }

    /**
     * No stored snapshot covers this range. Build the line from articles on the website, using each
     * article's publication time and the source rating in effect now. This is not the mix that was
     * recorded at the time.
     */
    private ManagementCoverageHistoryDto published(String metric, String range, String view, String base, Instant now) {
        ManagementIndex.Snapshot snapshot = index.snapshot();
        List<CoverageHistory.ArticleLean> articles = new ArrayList<>();
        int[] undated = new int[5];
        for (ManagementIndex.Entry entry : snapshot.published()) {
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                int lean = CoverageCalculator.index(bias.countedBias(article.article(), snapshot.proposals()));
                if (lean < 0) {
                    continue;
                }
                Instant at = article.publishedAt() != null ? article.publishedAt() : entry.createdAt();
                if (at == null) {
                    undated[lean]++;
                } else {
                    articles.add(new CoverageHistory.ArticleLean(at, lean));
                }
            }
        }
        articles.sort((left, right) -> left.at().compareTo(right.at()));
        int dated = articles.size();
        int extra = undated[0] + undated[1] + undated[2] + undated[3] + undated[4];
        if (dated + extra == 0) {
            return empty(metric, range, "recorded", view, base, NOT_ENOUGH, false);
        }
        Instant earliest = articles.isEmpty() ? now : articles.get(0).at();
        List<ManagementCoverageHistoryPointDto> points =
                CoverageHistory.running(articles, undated, buckets(range, now, earliest));
        boolean any = points.stream().anyMatch(point -> point.sample() > 0);
        return new ManagementCoverageHistoryDto(
                metric, range, "recorded", view, base, CoverageShares.METHOD,
                false, any ? null : NOT_ENOUGH, points, CoverageHistory.change(points, metric));
    }

    /**
     * Today's publication ratings on the articles published now. Earlier days are not reconstructed:
     * a rating change is not a versioned history of each article.
     */
    private ManagementCoverageHistoryDto live(String metric, String range, String view, String base) {
        ManagementIndex.Snapshot snapshot = index.snapshot();
        List<CoverageAnalytics.StoryTally> tallies = new ArrayList<>();
        for (ManagementIndex.Entry entry : snapshot.published()) {
            tallies.add(CoverageAnalytics.tally(entry.ref(), entry.items(), bias, snapshot.proposals()));
        }
        ManagementCoverageHistoryPointDto point = livePoint(tallies, view, base, metric);
        boolean enough = point.sample() > 0;
        return new ManagementCoverageHistoryDto(
                metric, range, "current_ratings", view, base, CoverageShares.METHOD,
                true, enough ? null : NOT_ENOUGH, enough ? List.of(point) : List.of(), List.of());
    }

    private ManagementCoverageHistoryPointDto livePoint(
            List<CoverageAnalytics.StoryTally> tallies, String view, String base, String metric) {
        Instant now = Instant.now();
        boolean all = "all".equals(base);
        if ("by_story".equals(view) && "distribution".equals(metric)) {
            CoverageAnalytics.StoryAverage average = CoverageAnalytics.average(tallies);
            ManagementCoveragePreciseDto precise = average.precise();
            List<ManagementCoverageShareDto> five = all ? precise.fiveAll() : precise.fiveRated();
            List<ManagementCoverageShareDto> three = all ? precise.threeAll() : precise.threeRated();
            int included = all ? average.includedAll() : average.includedRated();
            return fromShares(now, five, three, included);
        }
        int[] five = new int[5];
        int untracked = 0;
        int sources = 0;
        if ("by_source".equals(view)) {
            for (ManagementCoverageSourceDto source : CoverageAnalytics.sources(tallies)) {
                sources++;
                int index = index(source.lean());
                if (index >= 0) {
                    five[index]++;
                } else {
                    untracked++;
                }
            }
        } else {
            for (CoverageAnalytics.StoryTally tally : tallies) {
                for (int i = 0; i < 5; i++) {
                    five[i] += tally.five[i];
                }
                untracked += tally.unrated;
            }
        }
        int rated = 0;
        for (int count : five) {
            rated += count;
        }
        int sample = "by_source".equals(view) ? sources : rated + untracked;
        if ("completeness".equals(metric)) {
            int articles = 0;
            int ratedArticles = 0;
            for (CoverageAnalytics.StoryTally tally : tallies) {
                articles += tally.articles;
                ratedArticles += tally.ratedArticles();
            }
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(now), null, null, null, null, null, null, null, null,
                    CoverageShares.percent(ratedArticles, articles), articles, false);
        }
        boolean volume = "volume".equals(metric);
        int denominator = all ? rated + untracked : rated;
        if (!volume && denominator <= 0) {
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(now), null, null, null, null, null, null, null, null, null, 0, false);
        }
        if (volume) {
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(now),
                    (double) five[0], (double) five[1], (double) five[2], (double) five[3], (double) five[4],
                    (double) (five[0] + five[1]), (double) (five[3] + five[4]),
                    all ? (double) untracked : null, null, sample, false);
        }
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(now),
                CoverageShares.percent(five[0], denominator),
                CoverageShares.percent(five[1], denominator),
                CoverageShares.percent(five[2], denominator),
                CoverageShares.percent(five[3], denominator),
                CoverageShares.percent(five[4], denominator),
                CoverageShares.percent(five[0] + five[1], denominator),
                CoverageShares.percent(five[3] + five[4], denominator),
                all ? CoverageShares.percent(untracked, denominator) : null,
                null,
                denominator,
                false);
    }

    private static ManagementCoverageHistoryPointDto fromShares(
            Instant at,
            List<ManagementCoverageShareDto> five,
            List<ManagementCoverageShareDto> three,
            int sample) {
        if (sample <= 0) {
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(at), null, null, null, null, null, null, null, null, null, 0, false);
        }
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(at),
                share(five, "LEFT"),
                share(five, "LEAN_LEFT"),
                share(five, "CENTER"),
                share(five, "LEAN_RIGHT"),
                share(five, "RIGHT"),
                share(three, "LEFT"),
                share(three, "RIGHT"),
                share(five, "UNRATED"),
                null,
                sample,
                false);
    }

    private static Double share(List<ManagementCoverageShareDto> shares, String lean) {
        for (ManagementCoverageShareDto share : shares) {
            if (lean.equals(share.lean())) {
                return share.share();
            }
        }
        return null;
    }

    private static int index(String lean) {
        if (lean == null) {
            return -1;
        }
        try {
            return CoverageCalculator.index(Bias.valueOf(lean));
        } catch (IllegalArgumentException ex) {
            return -1;
        }
    }

    private List<CoverageHistory.Shot> before(Instant from) {
        return jdbc.query("""
                SELECT subject, occurred_at, left_count, lean_left_count, center_count,
                       lean_right_count, right_count, untracked_count
                FROM (
                    SELECT COALESCE(story_key, -event_key) AS subject, occurred_at,
                           left_count, lean_left_count, center_count, lean_right_count, right_count, untracked_count,
                           ROW_NUMBER() OVER (
                               PARTITION BY COALESCE(story_key, -event_key)
                               ORDER BY occurred_at DESC, distribution_key DESC) AS rn
                    FROM cluster.fact_distribution
                    WHERE occurred_at < ? AND COALESCE(story_key, event_key) IS NOT NULL
                ) earlier
                WHERE rn = 1
                """, (rs, row) -> shot(rs), Rates.ts(from));
    }

    private List<CoverageHistory.Shot> between(Instant from, Instant to) {
        return jdbc.query("""
                SELECT COALESCE(story_key, -event_key) AS subject, occurred_at,
                       left_count, lean_left_count, center_count, lean_right_count, right_count, untracked_count
                FROM cluster.fact_distribution
                WHERE occurred_at >= ? AND occurred_at <= ? AND COALESCE(story_key, event_key) IS NOT NULL
                ORDER BY occurred_at, distribution_key
                """, (rs, row) -> shot(rs), Rates.ts(from), Rates.ts(to));
    }

    private List<CoverageHistory.Shot> allShots() {
        return jdbc.query("""
                SELECT COALESCE(story_key, -event_key) AS subject, occurred_at,
                       left_count, lean_left_count, center_count, lean_right_count, right_count, untracked_count
                FROM cluster.fact_distribution
                WHERE COALESCE(story_key, event_key) IS NOT NULL
                ORDER BY occurred_at, distribution_key
                """, (rs, row) -> shot(rs));
    }

    private static CoverageHistory.Shot shot(ResultSet rs) throws SQLException {
        return new CoverageHistory.Shot(
                rs.getLong("subject"),
                Rates.instant(rs, "occurred_at"),
                rs.getInt("left_count"),
                rs.getInt("lean_left_count"),
                rs.getInt("center_count"),
                rs.getInt("lean_right_count"),
                rs.getInt("right_count"),
                rs.getInt("untracked_count"));
    }

    private static ManagementCoverageHistoryDto empty(
            String metric, String range, String basis, String view, String base, String unavailable, boolean liveOnly) {
        return new ManagementCoverageHistoryDto(
                metric, range, basis, view, base, CoverageShares.METHOD,
                liveOnly, unavailable, List.of(), List.of());
    }

    private static boolean known(String value, String... allowed) {
        for (String candidate : allowed) {
            if (candidate.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static Instant start(String range, Instant now) {
        return switch (range) {
            case "1d" -> now.minus(Duration.ofDays(1));
            case "1w" -> now.minus(Duration.ofDays(7));
            case "1m" -> now.minus(Duration.ofDays(30));
            case "3m" -> now.minus(Duration.ofDays(90));
            case "1y" -> now.minus(Duration.ofDays(365));
            default -> null;
        };
    }

    private static Instant earliest(List<CoverageHistory.Shot> baseline, List<CoverageHistory.Shot> events) {
        Instant earliest = null;
        for (CoverageHistory.Shot shot : baseline) {
            earliest = first(earliest, shot.at());
        }
        for (CoverageHistory.Shot shot : events) {
            earliest = first(earliest, shot.at());
        }
        return earliest;
    }

    private static Instant first(Instant current, Instant candidate) {
        if (candidate == null) {
            return current;
        }
        return current == null || candidate.isBefore(current) ? candidate : current;
    }

    static List<Instant> buckets(String range, Instant now, Instant earliest) {
        Instant end = now.truncatedTo(ChronoUnit.HOURS);
        if ("1d".equals(range)) {
            List<Instant> hours = new ArrayList<>(24);
            for (int i = 23; i >= 0; i--) {
                hours.add(end.minus(Duration.ofHours(i)));
            }
            if (hours.get(hours.size() - 1).isBefore(now)) {
                hours.add(now);
            }
            return hours;
        }
        int days = switch (range) {
            case "1w" -> 7;
            case "3m" -> 90;
            case "1y" -> 365;
            case "all" -> 0;
            default -> 30;
        };
        Instant start;
        int stepDays = 1;
        if ("all".equals(range)) {
            if (earliest == null) {
                return List.of(now);
            }
            start = earliest.truncatedTo(ChronoUnit.DAYS);
            long span = Duration.between(start, now).toDays();
            if (span > 180) {
                stepDays = 7;
            }
        } else {
            start = now.minus(Duration.ofDays(days)).truncatedTo(ChronoUnit.DAYS);
        }
        List<Instant> points = new ArrayList<>();
        Instant cursor = start;
        while (!cursor.isAfter(now)) {
            points.add(cursor);
            cursor = cursor.plus(Duration.ofDays(stepDays));
        }
        if (points.isEmpty() || points.get(points.size() - 1).isBefore(now)) {
            points.add(now);
        }
        return points;
    }
}
