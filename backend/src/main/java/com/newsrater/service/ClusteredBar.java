package com.newsrater.service;

import com.newsrater.model.Article;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Bar input for a clustered story: one publication per domain, and one per exact headline. */
final class ClusteredBar {

    private ClusteredBar() {
    }

    static List<Article> dedupe(List<Article> articles) {
        if (articles == null || articles.isEmpty()) {
            return List.of();
        }
        Set<String> headlines = new LinkedHashSet<>();
        Set<String> domains = new LinkedHashSet<>();
        List<Article> kept = new ArrayList<>();
        for (Article article : articles) {
            String headline = article.getTitle() == null
                    ? ""
                    : article.getTitle().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
            if (!headline.isEmpty() && !headlines.add(headline)) {
                continue;
            }
            String domain = article.getDomain() == null ? "" : article.getDomain().toLowerCase(Locale.ROOT);
            if (!domain.isEmpty() && !domains.add(domain)) {
                continue;
            }
            kept.add(article);
        }
        return List.copyOf(kept);
    }
}
