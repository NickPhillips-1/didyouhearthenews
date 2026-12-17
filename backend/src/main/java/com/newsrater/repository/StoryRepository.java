package com.newsrater.repository;

import com.newsrater.model.Story;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StoryRepository extends JpaRepository<Story, Long> {

    List<Story> findAllByOrderByCreatedAtDesc();

    /** Stories with articles and outlets, newest first. One query for the search panel. */
    @Query("""
            select distinct s from Story s
            left join fetch s.articles a
            left join fetch a.outlet
            order by s.createdAt desc
            """)
    List<Story> findAllForSearchIndex();
}
