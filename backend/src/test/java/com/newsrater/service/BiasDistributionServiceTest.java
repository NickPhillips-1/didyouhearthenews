package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BiasDistributionServiceTest {

    private final BiasDistributionService service = new BiasDistributionService();

    @Test
    void untrackedIsExcludedAndRemainderLandsOnRight() {
        BiasDistributionDto dto = service.compute(List.of(
                article(Bias.LEFT),
                article(Bias.CENTER),
                article(Bias.RIGHT),
                article(Bias.UNTRACKED)
        ));

        assertThat(dto.left()).isEqualTo(1);
        assertThat(dto.center()).isEqualTo(1);
        assertThat(dto.right()).isEqualTo(1);
        assertThat(dto.untracked()).isEqualTo(1);
        assertThat(dto.trackedTotal()).isEqualTo(3);
        assertThat(dto.leftPct()).isEqualTo(33);
        assertThat(dto.centerPct()).isEqualTo(33);
        assertThat(dto.rightPct()).isEqualTo(34);
        assertThat(dto.leftPct() + dto.centerPct() + dto.rightPct()).isEqualTo(100);
    }

    @Test
    void emptyAndAllUntrackedHaveNoBar() {
        assertThat(service.compute(List.of()).trackedTotal()).isZero();
        BiasDistributionDto onlyUnknown = service.compute(List.of(article(Bias.UNTRACKED), article(Bias.UNTRACKED)));
        assertThat(onlyUnknown.trackedTotal()).isZero();
        assertThat(onlyUnknown.leftPct() + onlyUnknown.centerPct() + onlyUnknown.rightPct()).isZero();
        assertThat(onlyUnknown.untracked()).isEqualTo(2);
    }

    @Test
    void proposalFoldsLeanAndLeavesAbstainUntracked() {
        Article left = untracked("left.example", "https://left.example/a");
        Article leanRight = untracked("lean.example", "https://lean.example/a");
        Article quiet = untracked("quiet.example", "https://quiet.example/a");
        Article again = untracked("left.example", "https://left.example/b");

        BiasDistributionDto dto = service.compute(List.of(left, leanRight, quiet, again), Map.of(
                "left.example", Bias.LEAN_LEFT,
                "lean.example", Bias.LEAN_RIGHT));

        assertThat(dto.left()).isEqualTo(2);
        assertThat(dto.center()).isZero();
        assertThat(dto.right()).isEqualTo(1);
        assertThat(dto.untracked()).isEqualTo(1);
        assertThat(dto.trackedTotal()).isEqualTo(3);
        assertThat(dto.leftPct() + dto.centerPct() + dto.rightPct()).isEqualTo(100);
    }

    @Test
    void catalogBiasWinsOverAProposalAndAnUntrackedOutletCanUseOne() {
        Article catalog = article(Bias.CENTER);
        Article outletUntracked = new Article("https://proposed.example/a", "Proposed.Example");
        outletUntracked.setOutlet(new Outlet("proposed.example", "Proposed", Bias.UNTRACKED));

        BiasDistributionDto dto = service.compute(List.of(catalog, outletUntracked), Map.of(
                "example.com", Bias.RIGHT,
                "proposed.example", Bias.LEAN_LEFT));

        assertThat(dto.center()).isEqualTo(1);
        assertThat(dto.left()).isEqualTo(1);
        assertThat(dto.right()).isZero();
        assertThat(dto.trackedTotal()).isEqualTo(2);
        assertThat(dto.untracked()).isZero();
        assertThat(dto.leftPct() + dto.centerPct() + dto.rightPct()).isEqualTo(100);
    }

    @Test
    void countedBiasKeepsTheProposalPointAndLetsCatalogWin() {
        Article leanLeft = untracked("Left.Example", "https://left.example/a");
        Article center = article(Bias.CENTER);
        Article right = untracked("right.example", "https://right.example/a");
        Article quiet = untracked("quiet.example", "https://quiet.example/a");
        Map<String, Bias> proposals = Map.of(
                "LEFT.EXAMPLE", Bias.LEAN_LEFT,
                "example.com", Bias.RIGHT,
                "right.example", Bias.RIGHT,
                "quiet.example", Bias.UNTRACKED);

        assertThat(service.countedBias(leanLeft, proposals)).isEqualTo(Bias.LEAN_LEFT);
        assertThat(service.countedBias(center, proposals)).isEqualTo(Bias.CENTER);
        assertThat(service.countedBias(right, proposals)).isEqualTo(Bias.RIGHT);
        assertThat(service.countedBias(quiet, proposals)).isNull();
        assertThat(service.compute(List.of(leanLeft, center, right, quiet), proposals).left()).isEqualTo(1);
        assertThat(service.compute(List.of(leanLeft, center, right, quiet), proposals).center()).isEqualTo(1);
        assertThat(service.compute(List.of(leanLeft, center, right, quiet), proposals).right()).isEqualTo(1);
        assertThat(service.compute(List.of(leanLeft, center, right, quiet), proposals).untracked()).isEqualTo(1);
    }

    @Test
    void roundingOverflowStillSumsTo100() {
        List<Article> articles = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            articles.add(article(Bias.LEFT));
        }
        for (int i = 0; i < 99; i++) {
            articles.add(article(Bias.CENTER));
        }
        BiasDistributionDto dto = service.compute(articles);
        assertThat(dto.trackedTotal()).isEqualTo(200);
        assertThat(dto.right()).isZero();
        assertThat(dto.leftPct() + dto.centerPct() + dto.rightPct()).isEqualTo(100);
        assertThat(dto.leftPct()).isBetween(0, 100);
        assertThat(dto.centerPct()).isBetween(0, 100);
        assertThat(dto.rightPct()).isBetween(0, 100);
    }

    private static Article article(Bias bias) {
        Article article = new Article("https://example.com/" + bias.name(), "example.com");
        if (bias != Bias.UNTRACKED) {
            article.setOutlet(new Outlet("example.com", "Example", bias));
        }
        return article;
    }

    private static Article untracked(String domain, String url) {
        return new Article(url, domain);
    }
}
