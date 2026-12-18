package com.newsrater.management;

import com.newsrater.dto.ManagementCoverageDto;
import com.newsrater.dto.ManagementCoveragePageDto;
import com.newsrater.dto.ManagementCoverageRowDto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Political coverage for every published story, computed from its current public articles with the
 * public bar's own calculation. {@code cluster.fact_distribution} is the history, not the source.
 */
@Service
public class ManagementCoverageService {

    static final Set<String> VIEWS = Set.of("by_article", "by_source");
    static final Set<String> FILTERS = Set.of("all", "no_ratings", "one_rated_source", "comparable", "has_unrated");
    static final Set<String> SORTS = Set.of("updated", "articles", "sources", "unrated");

    private final ManagementIndex index;

    public ManagementCoverageService(ManagementIndex index) {
        this.index = index;
    }

    public ManagementCoveragePageDto page(String view, String filter, String q, String sort, int page, int size) {
        String chosenView = view == null || view.isBlank() ? "by_article" : view;
        String chosenFilter = filter == null || filter.isBlank() ? "all" : filter;
        String chosenSort = sort == null || sort.isBlank() ? "updated" : sort;
        if (!VIEWS.contains(chosenView) || !FILTERS.contains(chosenFilter) || !SORTS.contains(chosenSort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown view, filter, or sort.");
        }
        int pageSize = size <= 0 ? 25 : Math.min(size, 100);
        int pageNumber = Math.max(0, page);
        ManagementIndex.Snapshot snapshot = index.snapshot();
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        boolean bySource = "by_source".equals(chosenView);
        List<Row> rows = new ArrayList<>();
        for (ManagementIndex.Entry entry : snapshot.published()) {
            if (!needle.isEmpty() && !entry.searchText().contains(needle)) {
                continue;
            }
            ManagementCoverageDto coverage = snapshot.coverage(entry);
            if (!keep(coverage, chosenFilter, bySource)) {
                continue;
            }
            rows.add(new Row(entry, coverage));
        }
        rows.sort(order(chosenSort, bySource));
        int from = Math.min(rows.size(), pageNumber * pageSize);
        int to = Math.min(rows.size(), from + pageSize);
        List<ManagementCoverageRowDto> items = rows.subList(from, to).stream()
                .map(row -> new ManagementCoverageRowDto(
                        row.entry().ref(),
                        row.entry().storyKey(),
                        row.entry().headline() == null ? "" : row.entry().headline(),
                        Rates.iso(row.entry().updatedAt()),
                        row.coverage()))
                .toList();
        return new ManagementCoveragePageDto(items, pageNumber, pageSize, rows.size(), snapshot.siteCoverage());
    }

    private static boolean keep(ManagementCoverageDto coverage, String filter, boolean bySource) {
        return switch (filter) {
            case "no_ratings" -> "NO_RATINGS".equals(coverage.state());
            case "one_rated_source" -> "ONE_RATED_SOURCE".equals(coverage.state());
            case "comparable" -> "COMPARABLE".equals(coverage.state());
            case "has_unrated" -> bySource ? coverage.unratedSources() > 0 : coverage.unratedArticles() > 0;
            default -> true;
        };
    }

    private static Comparator<Row> order(String sort, boolean bySource) {
        Comparator<Row> primary = switch (sort) {
            case "articles" -> Comparator.comparingInt(row -> row.coverage().articles());
            case "sources" -> Comparator.comparingInt(row -> row.coverage().sources());
            case "unrated" -> Comparator.comparingInt(row -> bySource
                    ? row.coverage().unratedSources() : row.coverage().unratedArticles());
            default -> Comparator.comparing(row -> row.entry().updatedAt(),
                    Comparator.nullsFirst(Comparator.naturalOrder()));
        };
        return primary.reversed().thenComparing(row -> row.entry().ref());
    }

    private record Row(ManagementIndex.Entry entry, ManagementCoverageDto coverage) {
    }
}
