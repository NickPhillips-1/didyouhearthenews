package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.newsrater.dto.ManagementCoveragePreciseDto;
import com.newsrater.dto.ManagementCoverageShareDto;
import com.newsrater.dto.ManagementCoverageSourceDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.service.BiasDistributionService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CoverageAnalyticsTest {

    private final BiasDistributionService bias = new BiasDistributionService();
    private final CoverageCalculator calculator = new CoverageCalculator(bias);

    @Test
    void equalCountsStayEqualAndDoNotHandARemainderToOneSide() {
        CoverageAnalytics.StoryTally tally = tally(List.of(
                item(Bias.LEFT, "https://left.example/a", "left"),
                item(Bias.CENTER, "https://center.example/a", "center"),
                item(Bias.RIGHT, "https://right.example/a", "right")));

        ManagementCoverageShareDto left = share(CoverageAnalytics.precise(tally.five, tally.unrated).threeRated(), "LEFT");
        ManagementCoverageShareDto center = share(CoverageAnalytics.precise(tally.five, tally.unrated).threeRated(), "CENTER");
        ManagementCoverageShareDto right = share(CoverageAnalytics.precise(tally.five, tally.unrated).threeRated(), "RIGHT");
        assertThat(left.share()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(center.share()).isEqualTo(left.share());
        assertThat(right.share()).isEqualTo(left.share());
        assertThat(left.count()).isEqualTo(1);

        var bar = calculator.coverage(List.of(
                item(Bias.LEFT, "https://left.example/a", "left"),
                item(Bias.CENTER, "https://center.example/a", "center"),
                item(Bias.RIGHT, "https://right.example/a", "right")), Map.of());
        assertThat(bar.threeWay().leftPct()).isEqualTo(33);
        assertThat(bar.threeWay().rightPct()).isEqualTo(34);
        assertThat(share(bar.precise().threeRated(), "LEFT").share()).isEqualTo(share(bar.precise().threeRated(), "RIGHT").share());
    }

    @Test
    void zeroDenominatorIsNullAndUnratedIsNotCenter() {
        CoverageAnalytics.StoryTally empty = tally(List.of());
        assertThat(share(CoverageAnalytics.precise(empty.five, empty.unrated).threeRated(), "CENTER").share()).isNull();

        CoverageAnalytics.StoryTally unrated = tally(List.of(item(Bias.UNTRACKED, "https://local.example/a", "local")));
        ManagementCoveragePreciseDto precise = CoverageAnalytics.precise(unrated.five, unrated.unrated);
        assertThat(share(precise.threeRated(), "CENTER").count()).isZero();
        assertThat(share(precise.threeRated(), "CENTER").share()).isNull();
        assertThat(share(precise.threeAll(), "UNRATED").share()).isEqualTo(100.0);
        assertThat(share(precise.threeAll(), "CENTER").share()).isEqualTo(0.0);
    }

    @Test
    void duplicateArticlesCountOnceAndSourcesOnceAcrossStories() {
        CoverageCalculator.Item again = item(Bias.LEFT, "https://left.example/a", "npr");
        CoverageAnalytics.StoryTally tally = tally(List.of(again, again));
        assertThat(tally.articles).isEqualTo(1);
        assertThat(tally.five[0]).isEqualTo(1);

        CoverageAnalytics.StoryTally other = CoverageAnalytics.tally("s2", List.of(
                item(Bias.LEFT, "https://left.example/b", "npr"),
                item(Bias.CENTER, "https://center.example/a", "reuters")), bias, Map.of());
        var sources = CoverageAnalytics.sources(List.of(tally, other));
        ManagementCoverageSourceDto npr = sources.stream().filter(source -> "npr".equals(source.identity())).findFirst().orElseThrow();
        assertThat(npr.articles()).isEqualTo(2);
        assertThat(npr.stories()).isEqualTo(2);
        assertThat(CoverageAnalytics.census(List.of(tally, other)).articles()).isEqualTo(3);
        assertThat(tally.ratedArticles() + other.ratedArticles()).isEqualTo(3);
    }

    @Test
    void byStoryWeightsEachStoryEquallyAndOmitsStoriesWithNoRatedArticles() {
        CoverageAnalytics.StoryTally left = tally(List.of(item(Bias.LEFT, "https://left.example/a", "left")));
        List<CoverageCalculator.Item> many = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            many.add(item(Bias.RIGHT, "https://right.example/" + i, "right"));
        }
        CoverageAnalytics.StoryTally right = CoverageAnalytics.tally("s-right", many, bias, Map.of());
        CoverageAnalytics.StoryTally unrated = CoverageAnalytics.tally("s-none", List.of(
                item(Bias.UNTRACKED, "https://local.example/a", "local")), bias, Map.of());
        CoverageAnalytics.StoryTally mixed = CoverageAnalytics.tally("s-mixed", List.of(
                item(Bias.CENTER, "https://center.example/a", "center"),
                item(Bias.UNTRACKED, "https://local.example/b", "other")), bias, Map.of());

        CoverageAnalytics.StoryAverage average = CoverageAnalytics.average(List.of(left, right, unrated, mixed));
        assertThat(average.includedRated()).isEqualTo(3);
        assertThat(average.omittedRated()).isEqualTo(1);
        assertThat(share(average.precise().threeRated(), "LEFT").share()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(share(average.precise().threeRated(), "RIGHT").share()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(share(average.precise().threeRated(), "CENTER").share()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(share(average.precise().threeAll(), "UNRATED").share()).isCloseTo(37.5, within(1e-9));
        assertThat(average.includedAll()).isEqualTo(4);
    }

    @Test
    void highConcentrationNeedsThreeArticlesAndHalfFromOneSource() {
        CoverageAnalytics.StoryTally heavy = CoverageAnalytics.tally("s", List.of(
                item(Bias.LEFT, "https://left.example/a", "npr"),
                item(Bias.LEFT, "https://left.example/b", "npr"),
                item(Bias.CENTER, "https://center.example/a", "reuters")), bias, Map.of());
        assertThat(heavy.concentrated).isTrue();
        CoverageAnalytics.StoryTally pair = tally(List.of(
                item(Bias.LEFT, "https://left.example/a", "npr"),
                item(Bias.CENTER, "https://center.example/a", "reuters")));
        assertThat(pair.concentrated).isFalse();
        assertThat(CoverageAnalytics.gaps(List.of(heavy, pair)).stream()
                .filter(gap -> "high_concentration".equals(gap.code())).findFirst().orElseThrow().stories()).isEqualTo(1);
        assertThat(CoverageAnalytics.gaps(List.of(heavy, pair)).stream()
                .filter(gap -> "one_category".equals(gap.code())).findFirst().orElseThrow().stories()).isZero();
    }

    @Test
    void recordedHistoryKeepsEqualSharesAndDoesNotRewriteAnEarlierSnapshot() {
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = Instant.parse("2026-02-01T00:00:00Z");
        CoverageHistory.Shot early = new CoverageHistory.Shot(1, first, 1, 0, 1, 0, 1, 0);
        CoverageHistory.Shot later = new CoverageHistory.Shot(1, second, 2, 0, 1, 0, 1, 0);
        var points = CoverageHistory.series(
                List.of(),
                List.of(early, later),
                List.of(first, second),
                "by_article",
                "rated",
                "distribution");
        assertThat(points.get(0).leftGroup()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(points.get(0).center()).isEqualTo(points.get(0).leftGroup());
        assertThat(points.get(0).rightGroup()).isEqualTo(points.get(0).leftGroup());
        assertThat(points.get(1).leftGroup()).isCloseTo(50.0, within(1e-9));
        assertThat(points.get(0).leftGroup()).isCloseTo(100.0 / 3, within(1e-9));
        var change = CoverageHistory.change(points, "distribution");
        assertThat(change.stream().filter(delta -> "LEFT_GROUP".equals(delta.lean())).findFirst().orElseThrow().points())
                .isCloseTo(50.0 - 100.0 / 3, within(1e-9));
    }

    @Test
    void byStoryHistoryAveragesStoriesAndSkipsAStoryWithNoRatedArticles() {
        Instant at = Instant.parse("2026-03-01T00:00:00Z");
        var points = CoverageHistory.series(
                List.of(
                        new CoverageHistory.Shot(1, at, 1, 0, 0, 0, 0, 0),
                        new CoverageHistory.Shot(2, at, 0, 0, 0, 0, 10, 0),
                        new CoverageHistory.Shot(3, at, 0, 0, 0, 0, 0, 4)),
                List.of(),
                List.of(at),
                "by_story",
                "rated",
                "distribution");
        assertThat(points.get(0).sample()).isEqualTo(2);
        assertThat(points.get(0).leftGroup()).isCloseTo(50.0, within(1e-9));
        assertThat(points.get(0).rightGroup()).isCloseTo(50.0, within(1e-9));
    }

    @Test
    void publicationTimesDrawALineWhenNoSnapshotWasStored() {
        Instant saturday = Instant.parse("2026-12-12T00:00:00Z");
        Instant sunday = Instant.parse("2026-12-13T00:00:00Z");
        Instant monday = Instant.parse("2026-12-14T00:00:00Z");
        var points = CoverageHistory.running(
                List.of(
                        new CoverageHistory.ArticleLean(saturday, 0),
                        new CoverageHistory.ArticleLean(sunday, 2),
                        new CoverageHistory.ArticleLean(monday, 4)),
                new int[5],
                List.of(saturday, sunday, monday));

        assertThat(points.get(0).sample()).isEqualTo(1);
        assertThat(points.get(0).leftGroup()).isEqualTo(100.0);
        assertThat(points.get(2).leftGroup()).isCloseTo(100.0 / 3, within(1e-9));
        assertThat(points.get(2).center()).isEqualTo(points.get(2).leftGroup());
        assertThat(points.get(2).rightGroup()).isEqualTo(points.get(2).leftGroup());
        assertThat(points.get(2).backfilled()).isTrue();
    }

    private CoverageAnalytics.StoryTally tally(List<CoverageCalculator.Item> items) {
        return CoverageAnalytics.tally("s1", items, bias, Map.of());
    }

    private static CoverageCalculator.Item item(Bias lean, String url, String identity) {
        Article article = new Article(url, identity + ".example");
        article.setOutlet(new Outlet(identity + ".example", identity, lean));
        return new CoverageCalculator.Item(article, identity, identity);
    }

    private static ManagementCoverageShareDto share(List<ManagementCoverageShareDto> shares, String lean) {
        return shares.stream().filter(share -> lean.equals(share.lean())).findFirst().orElseThrow();
    }
}
