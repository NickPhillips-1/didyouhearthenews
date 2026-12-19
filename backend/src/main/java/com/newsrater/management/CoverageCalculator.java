package com.newsrater.management;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.ManagementCoverageDto;
import com.newsrater.dto.ManagementCoverageSliceDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Political coverage for Management. The three-way bar is {@link BiasDistributionService#compute}, the
 * call the public story page makes, so it equals the public bar. The five-way split nests inside it:
 * Left's percent is shared between LEFT and LEAN_LEFT by largest remainder, Center is unchanged, and
 * Right's percent is shared between LEAN_RIGHT and RIGHT. Only a lean with articles can get a point.
 */
@Component
public class CoverageCalculator {

    static final Bias[] LEANS = {Bias.LEFT, Bias.LEAN_LEFT, Bias.CENTER, Bias.LEAN_RIGHT, Bias.RIGHT};

    private final BiasDistributionService bias;

    public CoverageCalculator(BiasDistributionService bias) {
        this.bias = bias;
    }

    /** One public article with the news source it counts for. */
    public record Item(Article article, String identity, String sourceName) {
    }

    public ManagementCoverageDto coverage(List<Item> items, Map<String, Bias> proposals) {
        List<Item> unique = dedupe(items);
        List<Article> articles = new ArrayList<>(unique.size());
        int[] five = new int[5];
        List<Set<String>> names = sets();
        Map<String, Item> firstBySource = new LinkedHashMap<>();
        for (Item item : unique) {
            articles.add(item.article());
            Bias lean = bias.countedBias(item.article(), proposals);
            int index = index(lean);
            if (index >= 0) {
                five[index]++;
                names.get(index).add(item.sourceName());
            }
            firstBySource.putIfAbsent(item.identity(), item);
        }
        BiasDistributionDto three = bias.compute(articles, proposals);

        List<Article> representatives = new ArrayList<>(firstBySource.size());
        int[] fiveBySource = new int[5];
        List<Set<String>> namesBySource = sets();
        List<String> unratedSourceNames = new ArrayList<>();
        for (Item item : firstBySource.values()) {
            representatives.add(item.article());
            int index = index(bias.countedBias(item.article(), proposals));
            if (index >= 0) {
                fiveBySource[index]++;
                namesBySource.get(index).add(item.sourceName());
            } else {
                unratedSourceNames.add(item.sourceName());
            }
        }
        BiasDistributionDto threeBySource = bias.compute(representatives, proposals);
        int ratedSources = threeBySource.trackedTotal();
        String state = ratedSources == 0 ? "NO_RATINGS" : ratedSources == 1 ? "ONE_RATED_SOURCE" : "COMPARABLE";
        return new ManagementCoverageDto(
                three,
                slices(three, five, names),
                threeBySource,
                slices(threeBySource, fiveBySource, namesBySource),
                articles.size(),
                three.trackedTotal(),
                three.untracked(),
                firstBySource.size(),
                ratedSources,
                threeBySource.untracked(),
                List.copyOf(unratedSourceNames),
                state,
                CoverageAnalytics.precise(five, three.untracked()),
                CoverageAnalytics.precise(fiveBySource, threeBySource.untracked()));
    }

    /** One row per stored article id, or per URL when the article has not been saved. */
    static List<Item> dedupe(List<Item> items) {
        Map<String, Item> seen = new LinkedHashMap<>();
        for (Item item : items) {
            if (item == null || item.article() == null) {
                continue;
            }
            seen.putIfAbsent(CoverageAnalytics.articleKey(item.article()), item);
        }
        return new ArrayList<>(seen.values());
    }

    /** The five leans in order, nested inside {@code three}. Percents are null only when nothing is rated. */
    static List<ManagementCoverageSliceDto> slices(BiasDistributionDto three, int[] five, List<Set<String>> names) {
        Integer[] pct = nest(three, five);
        List<ManagementCoverageSliceDto> slices = new ArrayList<>(5);
        for (int i = 0; i < 5; i++) {
            slices.add(new ManagementCoverageSliceDto(
                    LEANS[i].name(), five[i], pct[i], names == null ? List.of() : List.copyOf(names.get(i))));
        }
        return slices;
    }

    static Integer[] nest(BiasDistributionDto three, int[] five) {
        Integer[] pct = new Integer[5];
        if (three.trackedTotal() <= 0) {
            return pct;
        }
        int[] left = split(three.leftPct(), five[0], five[1], true);
        int[] right = split(three.rightPct(), five[3], five[4], false);
        pct[0] = left[0];
        pct[1] = left[1];
        pct[2] = three.centerPct();
        pct[3] = right[0];
        pct[4] = right[1];
        return pct;
    }

    /**
     * Shares {@code total} points between two leans in proportion to their counts. Ties go to the larger
     * count, then to the outer lean (LEFT for the left pair, RIGHT for the right pair).
     */
    static int[] split(int total, int first, int second, boolean firstIsOuter) {
        int count = first + second;
        if (total <= 0 || count <= 0) {
            return new int[] {0, 0};
        }
        double exactFirst = total * (double) first / count;
        double exactSecond = total * (double) second / count;
        int[] shares = {(int) Math.floor(exactFirst), (int) Math.floor(exactSecond)};
        double[] remainders = {
                first > 0 ? exactFirst - shares[0] : -1,
                second > 0 ? exactSecond - shares[1] : -1};
        int[] counts = {first, second};
        int leftover = total - shares[0] - shares[1];
        while (leftover > 0) {
            int pick = pick(remainders, counts, firstIsOuter ? 0 : 1);
            if (pick < 0) {
                break;
            }
            shares[pick]++;
            remainders[pick] = -1;
            leftover--;
        }
        return shares;
    }

    private static int pick(double[] remainders, int[] counts, int outer) {
        if (remainders[0] < 0 && remainders[1] < 0) {
            return -1;
        }
        if (remainders[0] < 0) {
            return 1;
        }
        if (remainders[1] < 0) {
            return 0;
        }
        int byRemainder = Double.compare(remainders[0], remainders[1]);
        if (byRemainder != 0) {
            return byRemainder > 0 ? 0 : 1;
        }
        if (counts[0] != counts[1]) {
            return counts[0] > counts[1] ? 0 : 1;
        }
        return outer;
    }

    static int index(Bias lean) {
        if (lean == null) {
            return -1;
        }
        return switch (lean) {
            case LEFT -> 0;
            case LEAN_LEFT -> 1;
            case CENTER -> 2;
            case LEAN_RIGHT -> 3;
            case RIGHT -> 4;
            case UNTRACKED -> -1;
        };
    }

    private static List<Set<String>> sets() {
        List<Set<String>> sets = new ArrayList<>(5);
        for (int i = 0; i < 5; i++) {
            sets.add(new LinkedHashSet<>());
        }
        return sets;
    }
}
