package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.config.FeatureFlags;
import com.newsrater.model.Article;
import com.newsrater.model.Story;
import com.newsrater.repository.ArticleRepository;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ArticleImageBackfillTest {

    @Test
    void clusteredRowsAreNotFetched() {
        Article clustered = new Article("https://www.reuters.com/clustered", "reuters.com");
        clustered.setFetchStatus(Article.FetchStatus.OK);
        clustered.setStory(new Story("Clustered", Story.Origin.CLUSTERED));
        Article pasted = new Article("https://www.reuters.com/pasted", "reuters.com");
        pasted.setFetchStatus(Article.FetchStatus.OK);
        pasted.setStory(new Story("Pasted", Story.Origin.MANUAL));

        AtomicInteger fetches = new AtomicInteger();
        ArticleFetchService fetchService = new ArticleFetchService() {
            @Override
            public FetchResult fetch(String url) {
                fetches.incrementAndGet();
                return new FetchResult(true, "Headline", "excerpt", null, "https://cdn.example/photo.jpg", null);
            }
        };
        FeatureFlags flags = new FeatureFlags();
        flags.setImageBackfill(true);
        ArticleImageBackfill backfill = new ArticleImageBackfill(articles(List.of(clustered, pasted)), fetchService, flags);

        backfill.fillMissingImages();

        assertThat(fetches).hasValue(1);
        assertThat(clustered.getImageUrl()).isNull();
        assertThat(pasted.getImageUrl()).isEqualTo("https://cdn.example/photo.jpg");
    }

    private static ArticleRepository articles(List<Article> rows) {
        Object instance = Proxy.newProxyInstance(
                ArticleRepository.class.getClassLoader(),
                new Class<?>[] {ArticleRepository.class},
                (unused, method, args) -> {
                    if ("findAll".equals(method.getName())) {
                        return rows;
                    }
                    if (method.getDeclaringClass() == Object.class) {
                        return method.getName().equals("toString") ? "articles" : 0;
                    }
                    return null;
                });
        return (ArticleRepository) instance;
    }
}
