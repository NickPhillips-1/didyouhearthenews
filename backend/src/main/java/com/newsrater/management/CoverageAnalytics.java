package com.newsrater.management;

import com.newsrater.dto.ManagementCoverageCensusDto;
import com.newsrater.dto.ManagementCoverageGapDto;
import com.newsrater.dto.ManagementCoveragePreciseDto;
import com.newsrater.dto.ManagementCoverageShareDto;
import com.newsrater.dto.ManagementCoverageSourceDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.service.BiasDistributionService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Political coverage counts for Management. A rating belongs to the news source. Unrated items are
 * never treated as Center. By article, each article counts once. By unique source, each source identity
 * counts once. By story, each story's article distribution is averaged with equal weight; a story with
 * nothing in the denominator is left out, not scored as Center. A partially rated story on the rated
 * base uses only its rated articles. On the all-articles base, unrated is its own category.
 */
final class CoverageAnalytics {

    private static final String[] FIVE = {"LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT"};

    private CoverageAnalytics() {
    }

    /** Stable article identity: the stored id, otherwise the URL. */
    static String articleKey(Article article) {
        if (article.getId() != null) {
            return "id:" + article.getId();
        }
        String url = article.getUrl();
        if (url != null && !url.isBlank()) {
            return "url:" + url;
        }
        return "row:" + System.identityHashCode(article);
    }

    /** One story's deduped articles and the sources they came from. */
    static final class StoryTally {
        final String ref;
        final int[] five = new int[5];
        int unrated;
        int articles;
        final Map<String, SourceBucket> sources = new LinkedHashMap<>();
        boolean concentrated;
        String topSource;
        int categories;

        StoryTally(String ref) {
            this.ref = ref;
        }

        int ratedArticles() {
            int rated = 0;
            for (int count : five) {
                rated += count;
            }
            return rated;
        }
    }

    static final class SourceBucket {
        final String identity;
        String name;
        Bias lean;
        int articles;
        final Set<String> stories = new LinkedHashSet<>();

        SourceBucket(String identity, String name) {
            this.identity = identity;
            this.name = name == null || name.isBlank() ? identity : name;
        }
    }

    /** Equal-weight story average. included and omitted follow the rated base and the all-articles base. */
    record StoryAverage(
            ManagementCoveragePreciseDto precise,
            int includedRated,
            int omittedRated,
            int includedAll,
            int omittedAll) {
    }

    static StoryTally tally(
            String ref,
            List<CoverageCalculator.Item> items,
            BiasDistributionService bias,
            Map<String, Bias> proposals) {
        StoryTally tally = new StoryTally(ref);
        Set<String> seen = new LinkedHashSet<>();
        for (CoverageCalculator.Item item : items) {
            if (item == null || item.article() == null || !seen.add(articleKey(item.article()))) {
                continue;
            }
            tally.articles++;
            Bias lean = bias.countedBias(item.article(), proposals);
            int index = CoverageCalculator.index(lean);
            if (index >= 0) {
                tally.five[index]++;
            } else {
                tally.unrated++;
            }
            String identity = item.identity() == null || item.identity().isBlank() ? articleKey(item.article()) : item.identity();
            SourceBucket bucket = tally.sources.computeIfAbsent(identity, key -> new SourceBucket(key, item.sourceName()));
            if ((bucket.name == null || bucket.name.isBlank()) && item.sourceName() != null) {
                bucket.name = item.sourceName();
            }
            bucket.articles++;
            if (tally.ref != null) {
                bucket.stories.add(tally.ref);
            }
            if (bucket.lean == null && lean != null && lean.side() != null) {
                bucket.lean = lean;
            }
        }
        tally.categories = categories(tally.five);
        int top = 0;
        String topName = null;
        for (SourceBucket bucket : tally.sources.values()) {
            if (bucket.articles > top) {
                top = bucket.articles;
                topName = bucket.name;
            }
        }
        tally.topSource = topName;
        tally.concentrated = tally.articles >= CoverageShares.CONCENTRATION_ARTICLES
                && top * 1.0 / tally.articles >= CoverageShares.CONCENTRATION_SHARE;
        return tally;
    }

    static int categories(int[] five) {
        int count = 0;
        if (five[0] + five[1] > 0) {
            count++;
        }
        if (five[2] > 0) {
            count++;
        }
        if (five[3] + five[4] > 0) {
            count++;
        }
        return count;
    }

    static ManagementCoveragePreciseDto precise(int[] five, int unrated) {
        return new ManagementCoveragePreciseDto(
                three(five, unrated, false),
                fiveShares(five, unrated, false),
                three(five, unrated, true),
                fiveShares(five, unrated, true));
    }

    /**
     * Each story counts once. Its internal distribution is its article counts. Stories with a zero
     * denominator are omitted from that base.
     */
    static StoryAverage average(List<StoryTally> stories) {
        double[] ratedFive = new double[5];
        double[] allFive = new double[5];
        double allUnrated = 0;
        int[] ratedSeen = new int[5];
        int[] allSeen = new int[5];
        int[] ratedGroup = new int[3];
        int[] allGroup = new int[4];
        int includedRated = 0;
        int omittedRated = 0;
        int includedAll = 0;
        int omittedAll = 0;
        for (StoryTally story : stories) {
            int rated = story.ratedArticles();
            int all = rated + story.unrated;
            if (rated <= 0) {
                omittedRated++;
            } else {
                includedRated++;
                accumulate(story.five, rated, ratedFive, ratedSeen);
                if (story.five[0] + story.five[1] > 0) {
                    ratedGroup[0]++;
                }
                if (story.five[2] > 0) {
                    ratedGroup[1]++;
                }
                if (story.five[3] + story.five[4] > 0) {
                    ratedGroup[2]++;
                }
            }
            if (all <= 0) {
                omittedAll++;
            } else {
                includedAll++;
                accumulate(story.five, all, allFive, allSeen);
                allUnrated += story.unrated / (double) all;
                if (story.five[0] + story.five[1] > 0) {
                    allGroup[0]++;
                }
                if (story.five[2] > 0) {
                    allGroup[1]++;
                }
                if (story.five[3] + story.five[4] > 0) {
                    allGroup[2]++;
                }
                if (story.unrated > 0) {
                    allGroup[3]++;
                }
            }
        }
        return new StoryAverage(
                new ManagementCoveragePreciseDto(
                        folded(ratedFive, 0, ratedGroup, 0, includedRated, false),
                        leans(ratedFive, ratedSeen, includedRated, false, 0, 0),
                        folded(allFive, allUnrated, allGroup, allGroup[3], includedAll, true),
                        leans(allFive, allSeen, includedAll, true, allUnrated, allGroup[3])),
                includedRated,
                omittedRated,
                includedAll,
                omittedAll);
    }

    static ManagementCoverageCensusDto census(List<StoryTally> stories) {
        int articles = 0;
        int ratedArticles = 0;
        int unratedArticles = 0;
        Map<String, SourceBucket> sources = new LinkedHashMap<>();
        for (StoryTally story : stories) {
            articles += story.articles;
            ratedArticles += story.ratedArticles();
            unratedArticles += story.unrated;
            for (SourceBucket bucket : story.sources.values()) {
                SourceBucket merged = sources.computeIfAbsent(bucket.identity, key -> new SourceBucket(key, bucket.name));
                merged.articles += bucket.articles;
                if (merged.lean == null) {
                    merged.lean = bucket.lean;
                }
            }
        }
        int ratedSources = 0;
        int unratedSources = 0;
        for (SourceBucket bucket : sources.values()) {
            if (bucket.lean != null && bucket.lean.side() != null) {
                ratedSources++;
            } else {
                unratedSources++;
            }
        }
        return new ManagementCoverageCensusDto(
                stories.size(),
                articles,
                sources.size(),
                ratedArticles,
                unratedArticles,
                ratedSources,
                unratedSources,
                CoverageShares.percent(ratedArticles, articles),
                CoverageShares.METHOD);
    }

    static List<ManagementCoverageGapDto> gaps(List<StoryTally> stories) {
        int none = 0;
        int one = 0;
        int two = 0;
        int three = 0;
        int unrated = 0;
        int concentrated = 0;
        for (StoryTally story : stories) {
            switch (story.categories) {
                case 1 -> one++;
                case 2 -> two++;
                case 3 -> three++;
                default -> none += story.ratedArticles() == 0 ? 1 : 0;
            }
            if (story.unrated > 0) {
                unrated++;
            }
            if (story.concentrated) {
                concentrated++;
            }
        }
        return List.of(
                new ManagementCoverageGapDto("no_ratings", none),
                new ManagementCoverageGapDto("one_category", one),
                new ManagementCoverageGapDto("two_categories", two),
                new ManagementCoverageGapDto("three_categories", three),
                new ManagementCoverageGapDto("has_unrated", unrated),
                new ManagementCoverageGapDto("high_concentration", concentrated));
    }

    static List<ManagementCoverageSourceDto> sources(List<StoryTally> stories) {
        int articles = 0;
        Map<String, SourceBucket> merged = new LinkedHashMap<>();
        for (StoryTally story : stories) {
            articles += story.articles;
            for (SourceBucket bucket : story.sources.values()) {
                SourceBucket row = merged.computeIfAbsent(bucket.identity, key -> new SourceBucket(key, bucket.name));
                row.articles += bucket.articles;
                row.stories.addAll(bucket.stories);
                if (row.lean == null) {
                    row.lean = bucket.lean;
                }
                if (bucket.name != null && !bucket.name.isBlank()) {
                    row.name = bucket.name;
                }
            }
        }
        List<ManagementCoverageSourceDto> rows = new ArrayList<>(merged.size());
        for (SourceBucket bucket : merged.values()) {
            boolean rated = bucket.lean != null && bucket.lean.side() != null;
            rows.add(new ManagementCoverageSourceDto(
                    bucket.identity,
                    bucket.name,
                    SourceIdentity.Directory.isPublisher(bucket.identity) ? bucket.identity : null,
                    rated ? bucket.lean.name() : null,
                    bucket.articles,
                    CoverageShares.percent(bucket.articles, articles),
                    bucket.stories.size(),
                    rated));
        }
        return rows;
    }

    private static List<ManagementCoverageShareDto> three(int[] five, int unrated, boolean all) {
        int left = five[0] + five[1];
        int center = five[2];
        int right = five[3] + five[4];
        int rated = left + center + right;
        int denominator = all ? rated + unrated : rated;
        List<ManagementCoverageShareDto> shares = new ArrayList<>(4);
        shares.add(share("LEFT", left, denominator));
        shares.add(share("CENTER", center, denominator));
        shares.add(share("RIGHT", right, denominator));
        if (all) {
            shares.add(share("UNRATED", unrated, denominator));
        }
        return List.copyOf(shares);
    }

    private static List<ManagementCoverageShareDto> fiveShares(int[] five, int unrated, boolean all) {
        int rated = 0;
        for (int count : five) {
            rated += count;
        }
        int denominator = all ? rated + unrated : rated;
        List<ManagementCoverageShareDto> shares = new ArrayList<>(6);
        for (int i = 0; i < 5; i++) {
            shares.add(share(FIVE[i], five[i], denominator));
        }
        if (all) {
            shares.add(share("UNRATED", unrated, denominator));
        }
        return List.copyOf(shares);
    }

    private static void accumulate(int[] five, int denominator, double[] fractions, int[] seen) {
        for (int i = 0; i < 5; i++) {
            fractions[i] += five[i] / (double) denominator;
            if (five[i] > 0) {
                seen[i]++;
            }
        }
    }

    private static List<ManagementCoverageShareDto> folded(
            double[] fractions, double unratedFraction, int[] group, int unratedStories, int included, boolean all) {
        List<ManagementCoverageShareDto> shares = new ArrayList<>(4);
        shares.add(mean("LEFT", group[0], fractions[0] + fractions[1], included));
        shares.add(mean("CENTER", group[1], fractions[2], included));
        shares.add(mean("RIGHT", group[2], fractions[3] + fractions[4], included));
        if (all) {
            shares.add(mean("UNRATED", unratedStories, unratedFraction, included));
        }
        return List.copyOf(shares);
    }

    private static List<ManagementCoverageShareDto> leans(
            double[] fractions, int[] seen, int included, boolean all, double unratedFraction, int unratedStories) {
        List<ManagementCoverageShareDto> shares = new ArrayList<>(6);
        for (int i = 0; i < 5; i++) {
            shares.add(mean(FIVE[i], seen[i], fractions[i], included));
        }
        if (all) {
            shares.add(mean("UNRATED", unratedStories, unratedFraction, included));
        }
        return List.copyOf(shares);
    }

    private static ManagementCoverageShareDto share(String lean, int count, int denominator) {
        return new ManagementCoverageShareDto(lean, count, CoverageShares.percent(count, denominator));
    }

    private static ManagementCoverageShareDto mean(String lean, int count, double fractionSum, int included) {
        if (included <= 0) {
            return new ManagementCoverageShareDto(lean, 0, null);
        }
        double value = fractionSum * 100.0 / included;
        return new ManagementCoverageShareDto(lean, count, Double.isFinite(value) ? value : null);
    }
}
