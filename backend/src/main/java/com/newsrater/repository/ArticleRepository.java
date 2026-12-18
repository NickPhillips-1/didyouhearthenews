package com.newsrater.repository;

import com.newsrater.model.Article;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ArticleRepository extends JpaRepository<Article, Long> {

    boolean existsByUrl(String url);

    java.util.List<Article> findByStory_Id(Long storyId);

    java.util.Optional<Article> findFirstByUrl(String url);
}
