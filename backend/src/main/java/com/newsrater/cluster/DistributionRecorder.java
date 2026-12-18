package com.newsrater.cluster;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.repository.ArticleRepository;
import com.newsrater.repository.ProposalLean;
import com.newsrater.service.BiasDistributionService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Stores the bar {@link BiasDistributionService} already computed. It does not score outlets. */
@Service
public class DistributionRecorder {

    private final ClusterStore store;
    private final ArticleRepository articles;
    private final ProposalLean proposals;
    private final BiasDistributionService bias;

    public DistributionRecorder(
            ClusterStore store,
            ArticleRepository articles,
            ProposalLean proposals,
            BiasDistributionService bias) {
        this.store = store;
        this.articles = articles;
        this.proposals = proposals;
        this.bias = bias;
    }

    public void record(long eventKey, String reason, Long articleKey) {
        Long storyKey = store.storyKey(eventKey);
        if (storyKey == null) {
            return;
        }
        recordStory(storyKey, eventKey, reason, articleKey, biasOf(articleKey));
    }

    public void recordStory(Long storyKey, Long eventKey, String reason, Long articleKey, String outletBias) {
        if (storyKey == null) {
            return;
        }
        Map<String, Bias> proposed = proposals.latestNonAbstain();
        List<Article> rows = articles.findByStory_Id(storyKey);
        BiasDistributionDto distribution = bias.compute(rows, proposed);
        int left = 0;
        int leanLeft = 0;
        int center = 0;
        int leanRight = 0;
        int right = 0;
        int untracked = 0;
        for (Article article : rows) {
            Bias counted = bias.countedBias(article, proposed);
            if (counted == null) {
                untracked++;
                continue;
            }
            switch (counted) {
                case LEFT -> left++;
                case LEAN_LEFT -> leanLeft++;
                case CENTER -> center++;
                case LEAN_RIGHT -> leanRight++;
                case RIGHT -> right++;
                case UNTRACKED -> untracked++;
            }
        }
        Long version = eventKey == null ? null : store.memberVersion(eventKey);
        store.insertDistribution(
                eventKey,
                storyKey,
                version,
                left,
                leanLeft,
                center,
                leanRight,
                right,
                untracked,
                distribution.trackedTotal(),
                distribution.leftPct(),
                distribution.centerPct(),
                distribution.rightPct(),
                reason,
                articleKey,
                outletBias);
    }

    private String biasOf(Long articleKey) {
        if (articleKey == null) {
            return null;
        }
        String url = store.canonicalUrl(articleKey);
        if (url == null || url.isBlank()) {
            return null;
        }
        return articles.findFirstByUrl(url)
                .map(Article::bias)
                .map(Bias::name)
                .orElse(null);
    }
}
