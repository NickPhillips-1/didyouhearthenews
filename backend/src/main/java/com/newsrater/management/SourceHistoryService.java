package com.newsrater.management;

import com.newsrater.dto.ManagementPointDto;
import com.newsrater.dto.ManagementSourceHistoryDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Collection history from stored timestamps. A bucket with no attempt is a gap, not a zero.
 * A day with no new article, after collection has been recorded, is a real zero.
 */
@Service
public class SourceHistoryService {

    static final List<String> METRICS = List.of(
            "articles_collected", "articles_published", "success_rate", "failed_attempts", "active_sources");

    private final JdbcTemplate jdbc;
    private final ManagementIndex index;

    public SourceHistoryService(JdbcTemplate jdbc, ManagementIndex index) {
        this.jdbc = jdbc;
        this.index = index;
    }

    public ManagementSourceHistoryDto history(String metric, String range, String code) {
        String chosen = metric == null || metric.isBlank() ? "articles_collected" : metric.trim();
        if (!METRICS.contains(chosen)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        }
        String source = code == null || code.isBlank() ? null : code.trim();
        if (source != null && !exists(source)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "News source not found");
        }
        Instant now = Instant.now();
        Window window = window(range, now);
        Window previous = new Window(window.range, window.from.minus(window.length()), window.from, window.bucket);
        boolean ratio = "success_rate".equals(chosen);
        boolean gaps = ratio || "failed_attempts".equals(chosen);
        Series current = series(chosen, window, source);
        Series before = series(chosen, previous, source);
        boolean available = current.ever || before.ever;
        List<ManagementPointDto> points = available ? points(window, current, gaps) : List.of();
        List<ManagementPointDto> earlier = available ? points(previous, before, gaps) : List.of();
        return new ManagementSourceHistoryDto(
                chosen,
                window.range,
                window.bucket,
                ratio ? "RATIO" : "COUNT",
                source,
                available,
                available ? null : "NO_HISTORY",
                available ? change(current, before, ratio) : null,
                points,
                earlier);
    }

    private boolean exists(String code) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = ? AND is_current = TRUE",
                Integer.class, code);
        return count != null && count > 0;
    }

    private Series series(String metric, Window window, String code) {
        return switch (metric) {
            case "articles_collected" -> counts("""
                    SELECT %s AS b, COUNT(*) AS n
                    FROM ingest.dim_article
                    WHERE inserted_at >= ? AND inserted_at < ?
                      AND (? IS NULL OR publisher_code = ?)
                    GROUP BY b
                    """.formatted(bucketOf("inserted_at", window)), """
                    SELECT COUNT(*) FROM ingest.dim_article
                    WHERE (? IS NULL OR publisher_code = ?)
                    """, window, code, false);
            case "articles_published" -> published(window, code);
            case "success_rate" -> runs(window, code, true);
            case "failed_attempts" -> runs(window, code, false);
            case "active_sources" -> counts("""
                    SELECT b, COUNT(*) AS n FROM (
                        SELECT %s AS b, publisher_code
                        FROM ingest.dim_article
                        WHERE inserted_at >= ? AND inserted_at < ?
                          AND (? IS NULL OR publisher_code = ?)
                        GROUP BY b, publisher_code
                    ) sources
                    GROUP BY b
                    """.formatted(bucketOf("inserted_at", window)), """
                    SELECT COUNT(*) FROM ingest.dim_article
                    WHERE (? IS NULL OR publisher_code = ?)
                    """, window, code, false);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown metric.");
        };
    }

    private Series counts(String grouped, String everSql, Window window, String code, boolean ratio) {
        Series series = new Series(ratio);
        jdbc.query(grouped, rs -> {
            series.values.put(rs.getLong("b"), new long[] {rs.getLong("n"), rs.getLong("n")});
        }, Rates.ts(window.from), Rates.ts(window.to), code, code);
        Long ever = jdbc.queryForObject(everSql, Long.class, code, code);
        series.ever = ever != null && ever > 0;
        return series;
    }

    private Series published(Window window, String code) {
        Series series = new Series(false);
        long size = MonitoringStore.seconds(window.bucket);
        for (ManagementIndex.Entry entry : index.snapshot().published()) {
            if (entry.createdAt() == null || entry.createdAt().isBefore(window.from) || !entry.createdAt().isBefore(window.to)) {
                continue;
            }
            int matched = 0;
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                if (article.collectedPublisher() == null) {
                    continue;
                }
                if (code == null || code.equals(article.collectedPublisher())) {
                    matched++;
                }
            }
            if (matched == 0) {
                continue;
            }
            long bucket = Math.floorDiv(entry.createdAt().getEpochSecond(), size);
            long[] row = series.values.computeIfAbsent(bucket, ignored -> new long[2]);
            row[0] += matched;
            row[1] += matched;
        }
        for (ManagementIndex.Entry entry : index.snapshot().published()) {
            for (ManagementIndex.PublicArticle article : entry.articles()) {
                if (article.collectedPublisher() == null) {
                    continue;
                }
                if (code == null || code.equals(article.collectedPublisher())) {
                    series.ever = true;
                    break;
                }
            }
            if (series.ever) {
                break;
            }
        }
        return series;
    }

    private Series runs(Window window, String code, boolean rate) {
        Series series = new Series(rate);
        jdbc.query("""
                SELECT %s AS b,
                       SUM(CASE WHEN r.status = 'SUCCEEDED' THEN 1 ELSE 0 END) AS ok,
                       SUM(CASE WHEN r.status = 'FAILED' THEN 1 ELSE 0 END) AS failed,
                       COUNT(*) AS finished
                FROM ingest.fact_ingestion_run r
                JOIN ingest.dim_source s ON s.source_code = r.source_code AND s.is_current = TRUE
                WHERE r.finished_at IS NOT NULL AND r.finished_at >= ? AND r.finished_at < ?
                  AND (? IS NULL OR s.publisher_code = ?)
                GROUP BY b
                """.formatted(bucketOf("r.finished_at", window)), rs -> {
            long finished = rs.getLong("finished");
            long value = rate ? rs.getLong("ok") : rs.getLong("failed");
            series.values.put(rs.getLong("b"), new long[] {value, finished});
        }, Rates.ts(window.from), Rates.ts(window.to), code, code);
        Long ever = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_ingestion_run r
                JOIN ingest.dim_source s ON s.source_code = r.source_code AND s.is_current = TRUE
                WHERE r.finished_at IS NOT NULL AND (? IS NULL OR s.publisher_code = ?)
                """, Long.class, code, code);
        series.ever = ever != null && ever > 0;
        return series;
    }

    private static List<ManagementPointDto> points(Window window, Series series, boolean gaps) {
        long size = MonitoringStore.seconds(window.bucket);
        List<ManagementPointDto> points = new ArrayList<>();
        for (Instant at : MonitoringStore.buckets(window.from, window.to, window.bucket)) {
            long[] row = series.values.get(Math.floorDiv(at.getEpochSecond(), size));
            if (row == null || row[1] == 0) {
                points.add(new ManagementPointDto(Rates.iso(at), gaps ? null : 0d, null, gaps ? null : 0L, true));
                continue;
            }
            double value = series.ratio ? row[0] / (double) row[1] : row[0];
            points.add(new ManagementPointDto(Rates.iso(at), Rates.finite(value), row[0], row[1], true));
        }
        return points;
    }

    private static Double change(Series current, Series previous, boolean ratio) {
        double now = total(current, ratio);
        double before = total(previous, ratio);
        if (!previous.ever || before == 0d || !Double.isFinite(now) || !Double.isFinite(before)) {
            return null;
        }
        return Rates.finite((now - before) / before);
    }

    private static double total(Series series, boolean ratio) {
        long numerator = 0;
        long sample = 0;
        for (long[] row : series.values.values()) {
            numerator += row[0];
            sample += row[1];
        }
        if (sample == 0) {
            return 0d;
        }
        return ratio ? numerator / (double) sample : numerator;
    }

    private static String bucketOf(String column, Window window) {
        return "CAST(FLOOR(EXTRACT(EPOCH FROM " + column + ") / " + MonitoringStore.seconds(window.bucket) + ") AS BIGINT)";
    }

    private static Window window(String range, Instant now) {
        String selected = range == null || range.isBlank() ? "1M" : range.trim().toUpperCase();
        Instant end;
        Instant start;
        String bucket;
        switch (selected) {
            case "1D" -> {
                end = MonitoringStore.floor(now, MonitoringStore.HOUR).plus(Duration.ofHours(1));
                start = end.minus(Duration.ofHours(24));
                bucket = MonitoringStore.HOUR;
            }
            case "1W" -> {
                end = MonitoringStore.floor(now, MonitoringStore.HOUR).plus(Duration.ofHours(1));
                start = end.minus(Duration.ofDays(7));
                bucket = MonitoringStore.HOUR;
            }
            case "1M", "3M", "1Y" -> {
                int days = "1M".equals(selected) ? 30 : "3M".equals(selected) ? 90 : 365;
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                start = end.minus(Duration.ofDays(days));
                bucket = MonitoringStore.DAY;
            }
            case "ALL" -> {
                end = MonitoringStore.floor(now, MonitoringStore.DAY).plus(Duration.ofDays(1));
                start = end.minus(Duration.ofDays(400));
                bucket = MonitoringStore.DAY;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range.");
        }
        return new Window(selected, start, end, bucket);
    }

    private record Window(String range, Instant from, Instant to, String bucket) {
        Duration length() {
            return Duration.between(from, to);
        }
    }

    private static final class Series {
        final boolean ratio;
        final Map<Long, long[]> values = new HashMap<>();
        boolean ever;

        Series(boolean ratio) {
            this.ratio = ratio;
        }
    }
}
