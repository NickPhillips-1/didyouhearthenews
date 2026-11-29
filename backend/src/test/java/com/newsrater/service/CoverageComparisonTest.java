package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.newsrater.dto.CoveragePointDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoverageComparisonTest {

    private static final String FUNDING =
            "The FAA asked Congress for emergency funding to replace the aging air traffic system.";
    private static final String TRAVELERS =
            "Passengers waited for hours after flights were grounded at airports nationwide.";
    private static final String FUNDING_AGAIN =
            "The FAA asked Congress for emergency funding to replace the aging air traffic system after the outage.";

    @Test
    void ledePrefersCenterAndSkipsAFailedFetch() {
        Article failedCenter = article(
                "https://reuters.example/a", "reuters.com", Bias.CENTER, "Reuters",
                "Reuters would have led with the funding request if the fetch had worked.",
                Article.FetchStatus.FAILED);
        Article left = article(
                "https://cnn.example/a", "cnn.com", Bias.LEAN_LEFT, "CNN",
                FUNDING, Article.FetchStatus.OK);
        Article right = article(
                "https://fox.example/a", "foxnews.com", Bias.RIGHT, "Fox News",
                TRAVELERS, Article.FetchStatus.OK);

        assertThat(CoverageComparison.lede(List.of(failedCenter, left, right))).isEqualTo(FUNDING);
    }

    @Test
    void ledeKeepsAnAbbreviation() {
        String excerpt = "View the latest news and breaking news today for U.S., world, weather, and politics.";
        Article left = article(
                "https://cnn.example/a", "cnn.com", Bias.LEAN_LEFT, "CNN",
                excerpt, Article.FetchStatus.OK);

        assertThat(CoverageComparison.lede(List.of(left)))
                .isEqualTo("View the latest news and breaking news today for U.S., world, weather, and politics.");
    }

    @Test
    void differenceQuotesTwoSidesWhenTheLedesDiverge() {
        Article center = article(
                "https://reuters.example/a", "reuters.com", Bias.CENTER, "Reuters",
                FUNDING, Article.FetchStatus.OK);
        Article right = article(
                "https://fox.example/a", "foxnews.com", Bias.RIGHT, "Fox News",
                TRAVELERS, Article.FetchStatus.OK);

        assertThat(CoverageComparison.difference(List.of(center, right)))
                .extracting(CoveragePointDto::side, CoveragePointDto::outletName, CoveragePointDto::text, CoveragePointDto::url)
                .containsExactly(
                        tuple("CENTER", "Reuters", FUNDING, "https://reuters.example/a"),
                        tuple("RIGHT", "Fox News", TRAVELERS, "https://fox.example/a"));
    }

    @Test
    void differenceStaysEmptyWhenTheLedesOverlap() {
        Article center = article(
                "https://reuters.example/a", "reuters.com", Bias.CENTER, "Reuters",
                FUNDING, Article.FetchStatus.OK);
        Article right = article(
                "https://fox.example/a", "foxnews.com", Bias.RIGHT, "Fox News",
                FUNDING_AGAIN, Article.FetchStatus.OK);

        assertThat(CoverageComparison.difference(List.of(center, right))).isEmpty();
    }

    @Test
    void sourcesMatchTheOutletsTheBarCounts() {
        Article failedCenter = article(
                "https://reuters.example/a", "reuters.com", Bias.CENTER, "Reuters",
                null, Article.FetchStatus.FAILED);
        Article right = article(
                "https://fox.example/a", "foxnews.com", Bias.RIGHT, "Fox News",
                TRAVELERS, Article.FetchStatus.OK);
        Article untracked = new Article("https://blog.example/a", "blog.example");
        untracked.setTitle("A blog");

        List<Article> articles = List.of(failedCenter, right, untracked);
        var distribution = new BiasDistributionService().compute(articles);

        assertThat(CoverageComparison.sources(articles))
                .extracting(source -> source.side(), source -> source.outletName())
                .containsExactly(
                        tuple("CENTER", "Reuters"),
                        tuple("RIGHT", "Fox News"));
        assertThat(distribution.center()).isEqualTo(1);
        assertThat(distribution.right()).isEqualTo(1);
        assertThat(distribution.untracked()).isEqualTo(1);
        assertThat(distribution.leftPct()).isZero();
        assertThat(distribution.centerPct()).isEqualTo(50);
        assertThat(distribution.rightPct()).isEqualTo(50);
    }

    private static Article article(
            String url,
            String domain,
            Bias bias,
            String outletName,
            String excerpt,
            Article.FetchStatus status) {
        Article article = new Article(url, domain);
        article.setOutlet(new Outlet(domain, outletName, bias));
        article.setExcerpt(excerpt);
        article.setTitle(outletName);
        article.setFetchStatus(status);
        return article;
    }
}
