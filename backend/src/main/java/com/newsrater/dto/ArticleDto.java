package com.newsrater.dto;

import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import java.time.Instant;

/**
 * Article as sent to the client. {@code bias} is the catalog rating and stays
 * {@code UNTRACKED} when the outlet is not in the catalog. {@code displayBias}
 * is the five-point lean that placed the article on the spectrum, or null when
 * it was not counted. It does not change the stored outlet.
 */
public record ArticleDto(
        Long id,
        String url,
        String domain,
        String title,
        String excerpt,
        String imageUrl,
        Instant publishedAt,
        String outletName,
        String bias,
        String biasLabel,
        String displayBias,
        String fetchStatus,
        String fetchError
) {
    public static ArticleDto from(Article a, Bias displayBias) {
        String outletName = a.getOutlet() != null ? a.getOutlet().getName() : a.getDomain();
        String shown = displayBias != null && displayBias.side() != null ? displayBias.name() : null;
        return new ArticleDto(
                a.getId(),
                a.getUrl(),
                a.getDomain(),
                a.getTitle(),
                a.getExcerpt(),
                a.getImageUrl(),
                a.getPublishedAt(),
                outletName,
                a.bias().name(),
                a.bias().label(),
                shown,
                a.getFetchStatus().name(),
                a.getFetchError()
        );
    }
}
