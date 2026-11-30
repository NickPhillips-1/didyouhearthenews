package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Generated inputs for {@link BiasDistributionService#compute}. This is the
 * code-level check; the TLA+ model in {@code formal/tla} covers story-create
 * ordering, not this arithmetic.
 */
class BiasDistributionPropertiesTest {

    private final BiasDistributionService service = new BiasDistributionService();

    @Property
    void percentsSumAndUntrackedStaysOutOfTheBase(@ForAll("articles") List<Article> articles) {
        BiasDistributionDto dto = service.compute(articles);
        int sum = dto.leftPct() + dto.centerPct() + dto.rightPct();
        assertThat(dto.trackedTotal()).isEqualTo(dto.left() + dto.center() + dto.right());
        assertThat(dto.untracked() + dto.trackedTotal()).isEqualTo(articles.size());
        if (dto.trackedTotal() == 0) {
            assertThat(sum).isZero();
        } else {
            assertThat(sum).isEqualTo(100);
        }
        assertThat(dto.leftPct()).isBetween(0, 100);
        assertThat(dto.centerPct()).isBetween(0, 100);
        assertThat(dto.rightPct()).isBetween(0, 100);
    }

    @Property
    void addingUntrackedDoesNotMovePercents(
            @ForAll("tracked") List<Article> tracked,
            @ForAll("untracked") List<Article> extra) {
        BiasDistributionDto before = service.compute(tracked);
        List<Article> withExtra = new ArrayList<>(tracked);
        withExtra.addAll(extra);
        BiasDistributionDto after = service.compute(withExtra);
        assertThat(after.leftPct()).isEqualTo(before.leftPct());
        assertThat(after.centerPct()).isEqualTo(before.centerPct());
        assertThat(after.rightPct()).isEqualTo(before.rightPct());
        assertThat(after.untracked()).isEqualTo(before.untracked() + extra.size());
    }

    @Property
    void proposalFallbackCountsEachArticleOnceAndPercentsStillSum(@ForAll("fallbacks") List<Fallback> rows) {
        List<Article> articles = new ArrayList<>();
        Map<String, Bias> proposals = new HashMap<>();
        int expectedLeft = 0;
        int expectedCenter = 0;
        int expectedRight = 0;
        int expectedUntracked = 0;
        for (int i = 0; i < rows.size(); i++) {
            Fallback row = rows.get(i);
            String domain = "d" + i + ".example";
            Article article = new Article("https://" + domain + "/a", domain);
            if (row.catalog()) {
                article.setOutlet(new Outlet(domain, "Outlet", row.catalogBias()));
            }
            articles.add(article);
            if (row.proposal() != null) {
                proposals.put(domain, row.proposal());
            }
            Bias.Side side = row.catalog()
                    ? row.catalogBias().side()
                    : row.proposal() == null ? null : row.proposal().side();
            if (side == null) {
                expectedUntracked++;
            } else {
                switch (side) {
                    case LEFT -> expectedLeft++;
                    case CENTER -> expectedCenter++;
                    case RIGHT -> expectedRight++;
                }
            }
        }

        BiasDistributionDto dto = service.compute(articles, proposals);
        assertThat(dto.left()).isEqualTo(expectedLeft);
        assertThat(dto.center()).isEqualTo(expectedCenter);
        assertThat(dto.right()).isEqualTo(expectedRight);
        assertThat(dto.untracked()).isEqualTo(expectedUntracked);
        assertThat(dto.trackedTotal()).isEqualTo(expectedLeft + expectedCenter + expectedRight);
        assertThat(dto.untracked() + dto.trackedTotal()).isEqualTo(articles.size());
        int sum = dto.leftPct() + dto.centerPct() + dto.rightPct();
        if (dto.trackedTotal() == 0) {
            assertThat(sum).isZero();
        } else {
            assertThat(sum).isEqualTo(100);
        }
    }

    @Provide
    Arbitrary<List<Article>> articles() {
        return article(true).list().ofMaxSize(40);
    }

    @Provide
    Arbitrary<List<Article>> tracked() {
        return article(false).list().ofMaxSize(30);
    }

    @Provide
    Arbitrary<List<Article>> untracked() {
        return Arbitraries.just(Bias.UNTRACKED).map(BiasDistributionPropertiesTest::articleFor).list().ofMaxSize(15);
    }

    private static Arbitrary<Article> article(boolean allowUntracked) {
        Arbitrary<Bias> bias = allowUntracked
                ? Arbitraries.of(Bias.values())
                : Arbitraries.of(Bias.LEFT, Bias.LEAN_LEFT, Bias.CENTER, Bias.LEAN_RIGHT, Bias.RIGHT);
        return bias.map(BiasDistributionPropertiesTest::articleFor);
    }

    @Provide
    Arbitrary<List<Fallback>> fallbacks() {
        Arbitrary<Bias> rated = Arbitraries.of(
                Bias.LEFT, Bias.LEAN_LEFT, Bias.CENTER, Bias.LEAN_RIGHT, Bias.RIGHT);
        Arbitrary<Bias> proposal = Arbitraries.of(
                Bias.LEFT, Bias.LEAN_LEFT, Bias.CENTER, Bias.LEAN_RIGHT, Bias.RIGHT, Bias.UNTRACKED)
                .injectNull(0.35);
        return Combinators.combine(Arbitraries.of(true, false), rated, proposal)
                .as(Fallback::new)
                .list()
                .ofMaxSize(24);
    }

    private record Fallback(boolean catalog, Bias catalogBias, Bias proposal) {
    }

    private static Article articleFor(Bias bias) {
        Article article = new Article("https://example.com/" + bias.name(), "example.com");
        if (bias != Bias.UNTRACKED) {
            article.setOutlet(new Outlet("example.com", "Example", bias));
        }
        return article;
    }
}
