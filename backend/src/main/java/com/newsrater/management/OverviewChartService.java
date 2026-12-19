package com.newsrater.management;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.ManagementDashboardChartDto;
import com.newsrater.dto.ManagementPointDto;
import com.newsrater.model.Article;
import com.newsrater.service.BiasDistributionService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Overview line charts. Published story and article lines are running totals of what is on the
 * website. Collected articles are a running total of ingest rows. Active news sources and stored
 * monitoring points keep gaps when a bucket has no measurement. Political coverage uses current
 * publication ratings on stories that existed by that bucket, not an article-level classification.
 */
@Service
public class OverviewChartService {

    private static final int ALL_DAY_CAP = 400;

    private final ManagementIndex index;
    private final ManagementSourceService sources;
    private final MonitoringStore store;
    private final BiasDistributionService bias;
    private final JdbcTemplate jdbc;

    public OverviewChartService(
            ManagementIndex index,
            ManagementSourceService sources,
            MonitoringStore store,
            BiasDistributionService bias,
            JdbcTemplate jdbc) {
        this.index = index;
        this.sources = sources;
        this.store = store;
        this.bias = bias;
        this.jdbc = jdbc;
    }

    public ManagementDashboardChartDto chart(String metric, String range) {
        Instant now = Instant.now();
        String code = metric == null || metric.isBlank() ? "published_stories" : metric.trim();
        Windows windows = windows(range, now);
        return switch (code) {
            case "published_stories" -> published(code, windows, now, false);
            case "published_articles" -> published(code, windows, now, true);
            case "articles_collected" -> collected(windows, now);
            case "active_news_sources" -> activeSources(windows, now);
            case "political_coverage" -> coverage(windows, now);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        };
    }

    private ManagementDashboardChartDto published(String metric, Windows windows, Instant now, boolean articles) {
        List<long[]> events = new ArrayList<>();
        for (ManagementIndex.Entry entry : index.snapshot().published()) {
            if (entry.createdAt() == null) {
                continue;
            }
            events.add(new long[] {entry.createdAt().toEpochMilli(), 1, entry.articleCount()});
        }
        events.sort(Comparator.comparingLong(row -> row[0]));
        List<ManagementPointDto> series = cumulative(events, windows, articles ? 2 : 1);
        double live = 0;
        for (ManagementIndex.Entry entry : index.snapshot().published()) {
            live += articles ? entry.articleCount() : 1;
        }
        return pack(metric, windows, now, "COUNT", live, series);
    }

    private ManagementDashboardChartDto collected(Windows windows, Instant now) {
        Long before = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_article WHERE inserted_at < ?",
                Long.class,
                Rates.ts(windows.from()));
        long running = before == null ? 0 : before;
        Map<Instant, Long> added = new HashMap<>();
        long size = MonitoringStore.seconds(windows.bucket());
        jdbc.query("""
                SELECT %s AS b, COUNT(*) AS n
                FROM ingest.dim_article
                WHERE inserted_at >= ? AND inserted_at < ?
                GROUP BY b
                """.formatted(bucketOf("inserted_at", size)), rs -> {
            added.put(Instant.ofEpochSecond(rs.getLong("b") * size), rs.getLong("n"));
        }, Rates.ts(windows.from()), Rates.ts(windows.to()));
        List<ManagementPointDto> series = new ArrayList<>();
        for (Instant at : MonitoringStore.buckets(windows.from(), windows.to(), windows.bucket())) {
            running += added.getOrDefault(at, 0L);
            series.add(point(at, (double) running, false));
        }
        Long live = jdbc.queryForObject("SELECT COUNT(*) FROM ingest.dim_article", Long.class);
        return pack("articles_collected", windows, now, "COUNT", live == null ? 0 : live, series);
    }

    private ManagementDashboardChartDto activeSources(Windows windows, Instant now) {
        TreeMap<Instant, MonitoringStore.Stored> stored =
                store.points(windows.bucket(), windows.from(), windows.to()).get("active_sources");
        List<ManagementPointDto> series = new ArrayList<>();
        for (Instant at : MonitoringStore.buckets(windows.from(), windows.to(), windows.bucket())) {
            MonitoringStore.Stored value = stored == null ? null : stored.get(at);
            series.add(value == null
                    ? point(at, null, false)
                    : point(at, value.value(), value.backfilled()));
        }
        long live = sources.publishers(now).stream()
                .filter(publisher -> publisher.collecting() && publisher.recent > 0)
                .count();
        return pack("active_news_sources", windows, now, "COUNT", (double) live, series);
    }

    private ManagementDashboardChartDto coverage(Windows windows, Instant now) {
        record Story(Instant at, List<Article> articles) {
        }
        List<Story> stories = new ArrayList<>();
        ManagementIndex.Snapshot snapshot = index.snapshot();
        for (ManagementIndex.Entry entry : snapshot.published()) {
            if (entry.createdAt() == null) {
                continue;
            }
            List<Article> articles = new ArrayList<>();
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                articles.add(article.article());
            }
            stories.add(new Story(entry.createdAt(), articles));
        }
        stories.sort(Comparator.comparing(Story::at));
        List<Article> growing = new ArrayList<>();
        int index = 0;
        while (index < stories.size() && stories.get(index).at().isBefore(windows.from())) {
            growing.addAll(stories.get(index).articles());
            index++;
        }
        List<ManagementPointDto> left = new ArrayList<>();
        List<ManagementPointDto> center = new ArrayList<>();
        List<ManagementPointDto> right = new ArrayList<>();
        for (Instant at : MonitoringStore.buckets(windows.from(), windows.to(), windows.bucket())) {
            Instant end = at.plusSeconds(MonitoringStore.seconds(windows.bucket()));
            while (index < stories.size() && stories.get(index).at().isBefore(end)) {
                growing.addAll(stories.get(index).articles());
                index++;
            }
            BiasDistributionDto dist = bias.compute(growing, snapshot.proposals());
            left.add(point(at, CoverageShares.ratio(dist.left(), dist.trackedTotal()), false));
            center.add(point(at, CoverageShares.ratio(dist.center(), dist.trackedTotal()), false));
            right.add(point(at, CoverageShares.ratio(dist.right(), dist.trackedTotal()), false));
        }
        BiasDistributionDto live = snapshot.siteCoverage().threeWay();
        Double current = CoverageShares.ratio(live.left(), live.trackedTotal());
        Double previous = firstValue(left);
        return new ManagementDashboardChartDto(
                "political_coverage",
                windows.range(),
                windows.bucket(),
                "RATIO",
                Rates.iso(now),
                current,
                previous,
                delta(current, previous),
                pct(current, previous),
                direction(delta(current, previous)),
                List.copyOf(left),
                List.copyOf(left),
                List.copyOf(center),
                List.copyOf(right));
    }

    private ManagementDashboardChartDto pack(
            String metric, Windows windows, Instant now, String unit, double live, List<ManagementPointDto> series) {
        Double current = Rates.finite(live);
        Double previous = firstValue(series);
        Double change = delta(current, previous);
        return new ManagementDashboardChartDto(
                metric,
                windows.range(),
                windows.bucket(),
                unit,
                Rates.iso(now),
                current,
                previous,
                change,
                pct(current, previous),
                direction(change),
                List.copyOf(series),
                List.of(),
                List.of(),
                List.of());
    }

    private static List<ManagementPointDto> cumulative(List<long[]> events, Windows windows, int column) {
        int index = 0;
        long running = 0;
        while (index < events.size() && events.get(index)[0] < windows.from().toEpochMilli()) {
            running += events.get(index)[column];
            index++;
        }
        List<ManagementPointDto> series = new ArrayList<>();
        for (Instant at : MonitoringStore.buckets(windows.from(), windows.to(), windows.bucket())) {
            long end = at.plusSeconds(MonitoringStore.seconds(windows.bucket())).toEpochMilli();
            while (index < events.size() && events.get(index)[0] < end) {
                running += events.get(index)[column];
                index++;
            }
            series.add(point(at, (double) running, false));
        }
        return series;
    }

    private Windows windows(String range, Instant now) {
        String selected = range == null || range.isBlank() ? "7d" : range.trim();
        Instant end;
        Instant start;
        String bucket;
        switch (selected) {
            case "24h" -> {
                end = MonitoringStore.floor(now, MonitoringStore.HOUR).plus(Duration.ofHours(1));
                start = end.minus(Duration.ofHours(24));
                bucket = MonitoringStore.HOUR;
            }
            case "7d", "30d", "90d", "365d" -> {
                int days = Integer.parseInt(selected.substring(0, selected.length() - 1));
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                start = end.minus(Duration.ofDays(days));
                bucket = MonitoringStore.DAY;
            }
            case "all" -> {
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                Instant earliest = earliest();
                Instant cap = end.minus(Duration.ofDays(ALL_DAY_CAP));
                start = earliest == null ? cap : earliest.isAfter(cap) ? MonitoringStore.floor(earliest, MonitoringStore.DAY) : cap;
                bucket = MonitoringStore.DAY;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        return new Windows(selected, start, end, bucket);
    }

    private Instant earliest() {
        Instant stories = jdbc.query(
                "SELECT MIN(created_at) AS first_at FROM PUBLIC.dim_story",
                rs -> rs.next() ? Rates.instant(rs, "first_at") : null);
        Instant collected = store.earliestActivity();
        if (stories == null) {
            return collected;
        }
        if (collected == null) {
            return stories;
        }
        return stories.isBefore(collected) ? stories : collected;
    }

    private static String bucketOf(String column, long size) {
        return "CAST(FLOOR(EXTRACT(EPOCH FROM " + column + ") / " + size + ") AS BIGINT)";
    }

    private static ManagementPointDto point(Instant at, Double value, boolean backfilled) {
        return new ManagementPointDto(Rates.iso(at), Rates.finite(value), null, null, backfilled);
    }

    private static Double firstValue(List<ManagementPointDto> series) {
        for (ManagementPointDto point : series) {
            if (point.value() != null) {
                return point.value();
            }
        }
        return null;
    }

    private static Double delta(Double current, Double previous) {
        if (current == null || previous == null) {
            return null;
        }
        return Rates.finite(current - previous);
    }

    private static Double pct(Double current, Double previous) {
        if (current == null || previous == null || previous == 0) {
            return null;
        }
        return Rates.finite((current - previous) / previous);
    }

    private static String direction(Double change) {
        if (change == null) {
            return null;
        }
        if (change > 0) {
            return "UP";
        }
        return change < 0 ? "DOWN" : "FLAT";
    }

    private record Windows(String range, Instant from, Instant to, String bucket) {
    }
}
