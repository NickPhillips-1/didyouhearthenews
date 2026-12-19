package com.newsrater.service;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Aggregates articles into the Left / Center / Right coverage bar. Each
 * article is counted once. A catalog lean that is not {@link Bias#UNTRACKED}
 * wins. Otherwise a non-abstain proposal is folded with {@link Bias#side()}.
 * Abstains and domains with no proposal stay untracked, outside the
 * percentage base.
 */
@Service
public class BiasDistributionService {

    public BiasDistributionDto compute(List<Article> articles) {
        return compute(articles, Map.of());
    }

    public BiasDistributionDto compute(List<Article> articles, Map<String, Bias> proposalsByDomain) {
        Map<String, Bias> proposals = normalize(proposalsByDomain);
        int left = 0;
        int center = 0;
        int right = 0;
        int untracked = 0;

        for (Article a : articles) {
            Bias.Side side = sideOf(a, proposals);
            if (side == null) {
                untracked++;
                continue;
            }
            switch (side) {
                case LEFT -> left++;
                case CENTER -> center++;
                case RIGHT -> right++;
            }
        }

        return fromCounts(left, center, right, untracked);
    }

    /**
     * The public rounding rule for a count of rated items. Untracked stays outside the base.
     * The three percents are 0 when nothing is rated, and otherwise sum to 100.
     */
    public BiasDistributionDto fromCounts(int left, int center, int right, int untracked) {
        int tracked = left + center + right;
        int leftPct = 0;
        int centerPct = 0;
        int rightPct = 0;
        if (tracked > 0) {
            leftPct = pct(left, tracked);
            centerPct = pct(center, tracked);
            // Remainder lands on Right so the three percents sum to 100.
            // If Left and Center each round up past 100, give the overflow back
            // to Center, then Left. Untracked stays out of this base.
            rightPct = 100 - leftPct - centerPct;
            if (rightPct < 0) {
                int overflow = -rightPct;
                int fromCenter = Math.min(centerPct, overflow);
                centerPct -= fromCenter;
                overflow -= fromCenter;
                leftPct -= overflow;
                rightPct = 0;
            }
        }
        return new BiasDistributionDto(
                left, center, right, untracked, tracked,
                leftPct, centerPct, rightPct
        );
    }

    private int pct(int part, int total) {
        if (total == 0) {
            return 0;
        }
        return Math.round(part * 100f / total);
    }

    /**
     * Five-point lean that counted this article. A catalog lean with a side
     * wins. Otherwise the latest non-abstain proposal is returned as
     * {@link Bias#LEFT}, {@link Bias#LEAN_LEFT}, {@link Bias#CENTER},
     * {@link Bias#LEAN_RIGHT}, or {@link Bias#RIGHT}, not folded. Null when
     * the article stays off the spectrum.
     */
    public Bias countedBias(Article article, Map<String, Bias> proposalsByDomain) {
        return counted(article, normalize(proposalsByDomain));
    }

    /**
     * Catalog lean first. A proposal is used only when the outlet has no
     * Left, Center, or Right side, and {@link Bias#side()} folds Lean Left
     * and Lean Right onto the bar.
     */
    private static Bias.Side sideOf(Article article, Map<String, Bias> proposals) {
        Bias bias = counted(article, proposals);
        return bias == null ? null : bias.side();
    }

    private static Bias counted(Article article, Map<String, Bias> proposals) {
        Bias catalog = article.bias();
        if (catalog != null && catalog.side() != null) {
            return catalog;
        }
        String domain = article.getDomain();
        if (domain == null || domain.isBlank()) {
            return null;
        }
        Bias proposed = proposals.get(domain.toLowerCase(Locale.ROOT));
        if (proposed == null || proposed.side() == null) {
            return null;
        }
        return proposed;
    }

    private static Map<String, Bias> normalize(Map<String, Bias> proposals) {
        if (proposals == null || proposals.isEmpty()) {
            return Map.of();
        }
        Map<String, Bias> normalized = new HashMap<>();
        for (Map.Entry<String, Bias> entry : proposals.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                continue;
            }
            normalized.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
        }
        return normalized;
    }
}
