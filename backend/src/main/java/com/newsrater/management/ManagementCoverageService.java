package com.newsrater.management;

import com.newsrater.dto.ManagementCoverageCensusDto;
import com.newsrater.dto.ManagementCoverageDto;
import com.newsrater.dto.ManagementCoverageGapDto;
import com.newsrater.dto.ManagementCoverageHistoryDto;
import com.newsrater.dto.ManagementCoveragePageDto;
import com.newsrater.dto.ManagementCoveragePreciseDto;
import com.newsrater.dto.ManagementCoverageRowDto;
import com.newsrater.dto.ManagementCoverageSourceDto;
import com.newsrater.service.BiasDistributionService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Political coverage for published stories. Counts come from the current public articles and the
 * publication rating. The integer bar stays what readers see. The precise percents do not move a
 * remainder onto one side.
 */
@Service
public class ManagementCoverageService {

    static final Set<String> VIEWS = Set.of("by_article", "by_source", "by_story");
    static final Set<String> BASES = Set.of("rated", "all");
    static final Set<String> FILTERS = Set.of(
            "all", "no_ratings", "one_rated_source", "comparable", "has_unrated",
            "one_category", "two_categories", "three_categories", "multiple_categories",
            "high_concentration", "front_page");
    static final Set<String> SORTS = Set.of(
            "updated", "articles", "sources", "unrated", "headline", "rated", "categories");

    private final ManagementIndex index;
    private final CoverageCalculator calculator;
    private final BiasDistributionService bias;
    private final CoverageHistoryService history;

    public ManagementCoverageService(
            ManagementIndex index,
            CoverageCalculator calculator,
            BiasDistributionService bias,
            CoverageHistoryService history) {
        this.index = index;
        this.calculator = calculator;
        this.bias = bias;
        this.history = history;
    }

    public ManagementCoveragePageDto page(
            String view,
            String base,
            String filter,
            String q,
            String sort,
            String source,
            String from,
            String to,
            String ids,
            int page,
            int size) {
        String chosenView = blank(view) ? "by_article" : view;
        String chosenBase = blank(base) ? "rated" : base;
        String chosenFilter = blank(filter) ? "all" : filter;
        String chosenSort = blank(sort) ? "updated" : sort;
        if (!VIEWS.contains(chosenView) || !BASES.contains(chosenBase)
                || !FILTERS.contains(chosenFilter) || !SORTS.contains(chosenSort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown view, filter, or sort.");
        }
        Instant fromAt = instant(from, false);
        Instant toAt = instant(to, true);
        if (fromAt != null && toAt != null && fromAt.isAfter(toAt)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start date is after the end date.");
        }
        Set<Long> storyIds = ids(ids);
        int pageSize = size <= 0 ? 25 : Math.min(size, 100);
        int pageNumber = Math.max(0, page);
        ManagementIndex.Snapshot snapshot = index.snapshot();
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        String sourceId = blank(source) ? null : source.trim();
        boolean allBase = "all".equals(chosenBase);

        List<Prepared> matched = new ArrayList<>();
        for (ManagementIndex.Entry entry : snapshot.published()) {
            if (!needle.isEmpty() && !entry.searchText().contains(needle)) {
                continue;
            }
            if (fromAt != null && (entry.updatedAt() == null || entry.updatedAt().isBefore(fromAt))) {
                continue;
            }
            if (toAt != null && (entry.updatedAt() == null || !entry.updatedAt().isBefore(toAt))) {
                continue;
            }
            if ("front_page".equals(chosenFilter) && (entry.storyKey() == null || !storyIds.contains(entry.storyKey()))) {
                continue;
            }
            ManagementCoverageDto coverage = snapshot.coverage(entry);
            CoverageAnalytics.StoryTally tally = CoverageAnalytics.tally(entry.ref(), entry.items(), bias, snapshot.proposals());
            matched.add(new Prepared(entry, coverage, tally));
        }
        List<ManagementCoverageGapDto> gaps = CoverageAnalytics.gaps(tallies(matched));
        List<Prepared> gapFiltered = new ArrayList<>();
        for (Prepared row : matched) {
            if (keep(row, chosenFilter)) {
                gapFiltered.add(row);
            }
        }
        List<ManagementCoverageSourceDto> sources = CoverageAnalytics.sources(tallies(gapFiltered));
        List<Prepared> scoped = new ArrayList<>();
        for (Prepared row : gapFiltered) {
            if (sourceId == null || row.tally().sources.containsKey(sourceId)) {
                scoped.add(row);
            }
        }
        scoped.sort(order(chosenSort));
        int fromIndex = Math.min(scoped.size(), pageNumber * pageSize);
        int toIndex = Math.min(scoped.size(), fromIndex + pageSize);
        List<ManagementCoverageRowDto> items = new ArrayList<>();
        for (Prepared row : scoped.subList(fromIndex, toIndex)) {
            items.add(new ManagementCoverageRowDto(
                    row.entry().ref(),
                    row.entry().storyKey(),
                    row.entry().headline() == null ? "" : row.entry().headline(),
                    Rates.iso(row.entry().updatedAt()),
                    row.coverage(),
                    row.tally().categories,
                    CoverageShares.percent(row.tally().ratedArticles(), row.tally().articles),
                    row.tally().concentrated,
                    row.tally().topSource));
        }
        List<CoverageCalculator.Item> itemsInScope = new ArrayList<>();
        for (Prepared row : scoped) {
            itemsInScope.addAll(row.entry().items());
        }
        ManagementCoverageDto site = calculator.coverage(itemsInScope, snapshot.proposals());
        ManagementCoverageCensusDto census = CoverageAnalytics.census(tallies(scoped));
        CoverageAnalytics.StoryAverage average = CoverageAnalytics.average(tallies(scoped));
        ManagementCoveragePreciseDto byStory = average.precise();
        int included = allBase ? average.includedAll() : average.includedRated();
        int omitted = allBase ? average.omittedAll() : average.omittedRated();
        return new ManagementCoveragePageDto(
                items, pageNumber, pageSize, scoped.size(), site, census, byStory, included, omitted, gaps, sources);
    }

    public ManagementCoverageHistoryDto history(String metric, String range, String basis, String view, String base) {
        return history.history(metric, range, basis, view, base);
    }

    private static boolean keep(Prepared row, String filter) {
        ManagementCoverageDto coverage = row.coverage();
        return switch (filter) {
            case "no_ratings" -> row.tally().ratedArticles() == 0;
            case "one_rated_source" -> "ONE_RATED_SOURCE".equals(coverage.state());
            case "comparable" -> "COMPARABLE".equals(coverage.state());
            case "has_unrated" -> row.tally().unrated > 0;
            case "one_category" -> row.tally().categories == 1;
            case "two_categories" -> row.tally().categories == 2;
            case "three_categories" -> row.tally().categories == 3;
            case "multiple_categories" -> row.tally().categories >= 2;
            case "high_concentration" -> row.tally().concentrated;
            default -> true;
        };
    }

    private static Comparator<Prepared> order(String sort) {
        Comparator<Prepared> primary = switch (sort) {
            case "articles" -> Comparator.comparingInt(row -> row.coverage().articles());
            case "sources" -> Comparator.comparingInt(row -> row.coverage().sources());
            case "unrated" -> Comparator.comparingInt(row -> row.tally().unrated);
            case "headline" -> Comparator.comparing(row -> row.entry().headline() == null
                    ? "" : row.entry().headline().toLowerCase(Locale.ROOT));
            case "rated" -> Comparator.comparing(row -> CoverageShares.percent(row.tally().ratedArticles(), row.tally().articles),
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            case "categories" -> Comparator.comparingInt(row -> row.tally().categories);
            default -> Comparator.comparing(row -> row.entry().updatedAt(), Comparator.nullsFirst(Comparator.naturalOrder()));
        };
        Comparator<Prepared> directed = "headline".equals(sort) ? primary : primary.reversed();
        return directed.thenComparing(row -> row.entry().ref());
    }

    private static List<CoverageAnalytics.StoryTally> tallies(List<Prepared> rows) {
        List<CoverageAnalytics.StoryTally> tallies = new ArrayList<>(rows.size());
        for (Prepared row : rows) {
            tallies.add(row.tally());
        }
        return tallies;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static Instant instant(String day, boolean end) {
        if (blank(day)) {
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(day.trim());
            LocalDate point = end ? date.plusDays(1) : date;
            return point.atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates must be yyyy-mm-dd.");
        }
    }

    private static Set<Long> ids(String raw) {
        Set<Long> ids = new LinkedHashSet<>();
        if (blank(raw)) {
            return ids;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Story ids must be numbers.");
            }
            if (ids.size() > 200) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most 200 story ids.");
            }
        }
        return ids;
    }

    private record Prepared(
            ManagementIndex.Entry entry,
            ManagementCoverageDto coverage,
            CoverageAnalytics.StoryTally tally) {
    }
}
