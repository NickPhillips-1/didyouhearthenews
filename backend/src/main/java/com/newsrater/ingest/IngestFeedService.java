package com.newsrater.ingest;

import com.newsrater.dto.FeedItemDto;
import com.newsrater.service.ArticleFetchService;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Recent ingest articles for the home feed: a headline, a canonical URL, and
 * the briefing photo already stored for that URL. Published in the last 24
 * hours, newest first, at most 20. Ingest facts stay headline-only; the photo
 * comes from the opened story.
 */
@Service
public class IngestFeedService {

    private final JdbcTemplate jdbc;

    public IngestFeedService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<FeedItemDto> list() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(24));
        return jdbc.query("""
                SELECT p.name AS publisher_name,
                       f.headline,
                       f.published_at,
                       a.canonical_url,
                       (
                           SELECT pa.image_url
                           FROM PUBLIC.fact_article pa
                           WHERE pa.url = a.canonical_url
                             AND pa.fetch_status = 'OK'
                             AND pa.image_url IS NOT NULL
                           ORDER BY pa.article_key
                           FETCH FIRST 1 ROW ONLY
                       ) AS image_url
                FROM ingest.fact_article f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                JOIN ingest.dim_publisher p
                    ON p.publisher_code = f.publisher_code
                   AND p.is_current = TRUE
                WHERE f.headline IS NOT NULL
                  AND a.canonical_url IS NOT NULL
                  AND f.published_at >= ?
                ORDER BY f.published_at DESC
                FETCH FIRST 20 ROWS ONLY
                """,
                (rs, rowNum) -> new FeedItemDto(
                        rs.getString("publisher_name"),
                        rs.getString("headline"),
                        readInstant(rs.getObject("published_at", OffsetDateTime.class)),
                        rs.getString("canonical_url"),
                        storyPhoto(rs.getString("image_url"))),
                SqlTime.ts(cutoff));
    }

    /** Share defaults and tracking pixels are not a story photo. */
    private static String storyPhoto(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank() || ArticleFetchService.isGenericImage(imageUrl)) {
            return null;
        }
        return imageUrl;
    }

    private static Instant readInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
