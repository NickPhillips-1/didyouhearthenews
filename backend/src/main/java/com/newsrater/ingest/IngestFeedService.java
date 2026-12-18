package com.newsrater.ingest;

import com.newsrater.dto.BiasDistributionDto;
import com.newsrater.dto.FeedItemDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.repository.ProposalLean;
import com.newsrater.service.ArticleFetchService;
import com.newsrater.service.BiasDistributionService;
import com.newsrater.service.DomainUtil;
import com.newsrater.service.LifeDesk;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Recent ingest articles for the home feed: a headline, a canonical URL, and
 * a photo. Published in the last 24 hours, newest first, at most eight.
 * Sports, Entertainment, Education, and Lifestyle headlines are left out. A
 * headline is included only when that publisher has a current source with
 * {@code approved} and {@code enabled} set. The corpus row stays either way.
 * The photo is the opened briefing picture when that URL has one, otherwise
 * the image URL stored with the ingest fact. Share defaults stay off the row.
 * The bar is that one outlet, catalog lean first and then a non-abstain proposal.
 * An approved member of a published event points at that clustered briefing.
 * A headline still on the review queue stays in the list and does not.
 * A headline on a story an administrator hid is left out, so a click cannot paste it back.
 */
@Service
public class IngestFeedService {

    private final JdbcTemplate jdbc;
    private final BiasDistributionService distribution;
    private final ProposalLean lean;

    public IngestFeedService(JdbcTemplate jdbc, BiasDistributionService distribution, ProposalLean lean) {
        this.jdbc = jdbc;
        this.distribution = distribution;
        this.lean = lean;
    }

    public List<FeedItemDto> list() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(24));
        Map<String, Bias> proposed = lean.latestNonAbstain();
        List<FeedItemDto> recent = jdbc.query("""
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
                       ) AS briefing_image,
                       f.image_url AS feed_image,
                       CASE
                           WHEN EXISTS (
                               SELECT 1
                               FROM cluster.fact_membership pending
                               WHERE pending.article_key = f.article_key
                                 AND pending.state = 'PENDING'
                           ) THEN NULL
                           ELSE COALESCE(
                               (
                                   SELECT e.story_key
                                   FROM cluster.fact_membership member
                                   JOIN cluster.dim_event e ON e.event_key = member.event_key
                                   WHERE member.article_key = f.article_key
                                     AND member.state = 'APPROVED'
                                     AND e.story_key IS NOT NULL
                                   ORDER BY e.event_key
                                   FETCH FIRST 1 ROW ONLY
                               ),
                               (
                                   SELECT s.story_key
                                   FROM PUBLIC.dim_story s
                                   JOIN PUBLIC.fact_article pa ON pa.story_key = s.story_key
                                   WHERE pa.url = a.canonical_url
                                     AND s.title = f.headline
                                   ORDER BY s.story_key DESC
                                   FETCH FIRST 1 ROW ONLY
                               )
                           )
                       END AS story_id,
                       EXISTS (
                           SELECT 1
                           FROM cluster.fact_membership pending
                           WHERE pending.article_key = f.article_key
                             AND pending.state = 'PENDING'
                       ) AS awaiting_review
                FROM ingest.fact_article f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                JOIN ingest.dim_publisher p
                    ON p.publisher_code = f.publisher_code
                   AND p.is_current = TRUE
                WHERE f.headline IS NOT NULL
                  AND a.canonical_url IS NOT NULL
                  AND f.published_at >= ?
                  AND EXISTS (
                      SELECT 1
                      FROM ingest.dim_source s
                      WHERE s.publisher_code = p.publisher_code
                        AND s.is_current = TRUE
                        AND s.approved = TRUE
                        AND s.enabled = TRUE
                  )
                  AND NOT EXISTS (
                      SELECT 1
                      FROM PUBLIC.fact_article hidden_article
                      JOIN PUBLIC.dim_story hidden_story ON hidden_story.story_key = hidden_article.story_key
                      WHERE hidden_article.url = a.canonical_url
                        AND hidden_story.hidden_at IS NOT NULL
                  )
                  AND NOT EXISTS (
                      SELECT 1
                      FROM cluster.fact_membership hidden_member
                      JOIN cluster.dim_event hidden_event ON hidden_event.event_key = hidden_member.event_key
                      JOIN PUBLIC.dim_story hidden_story ON hidden_story.story_key = hidden_event.story_key
                      WHERE hidden_member.article_key = f.article_key
                        AND hidden_member.state = 'APPROVED'
                        AND hidden_story.hidden_at IS NOT NULL
                  )
                ORDER BY f.published_at DESC
                FETCH FIRST 64 ROWS ONLY
                """,
                (rs, rowNum) -> new FeedItemDto(
                        rs.getString("publisher_name"),
                        rs.getString("headline"),
                        readInstant(rs.getObject("published_at", OffsetDateTime.class)),
                        rs.getString("canonical_url"),
                        firstPhoto(rs.getString("briefing_image"), rs.getString("feed_image")),
                        distributionFor(rs.getString("canonical_url"), proposed),
                        rs.getObject("story_id", Long.class),
                        rs.getBoolean("awaiting_review")),
                SqlTime.ts(cutoff));
        return recent.stream()
                .filter(item -> !LifeDesk.excluded(item.headline()))
                .limit(8)
                .toList();
    }

    /**
     * One article. The catalog row for the full host wins, then the registrable
     * domain, the same order as {@code OutletMatcher}. A proposal fills a domain
     * that has no Left, Center, or Right side.
     */
    private BiasDistributionDto distributionFor(String url, Map<String, Bias> proposed) {
        String domain = DomainUtil.registrableDomain(url);
        if (domain == null) {
            domain = DomainUtil.publisherHost(url);
        }
        if (domain == null) {
            domain = "unknown";
        }
        Article article = new Article(url, domain);
        Bias catalog = catalogBias(url);
        if (catalog != null) {
            article.setOutlet(new Outlet(domain, domain, catalog));
        }
        return distribution.compute(List.of(article), proposed);
    }

    private Bias catalogBias(String url) {
        String host = DomainUtil.publisherHost(url);
        Bias exact = readBias(host);
        if (exact != null) {
            return exact;
        }
        String registrable = DomainUtil.registrableDomain(url);
        if (registrable == null || registrable.equals(host)) {
            return null;
        }
        return readBias(registrable);
    }

    private Bias readBias(String domain) {
        if (domain == null || domain.isBlank()) {
            return null;
        }
        List<String> rows = jdbc.query(
                "SELECT CAST(bias AS VARCHAR) FROM dim_outlet WHERE domain = ?",
                (rs, rowNum) -> rs.getString(1),
                domain);
        if (rows.isEmpty() || rows.get(0) == null) {
            return null;
        }
        return Bias.valueOf(rows.get(0));
    }

    /** An opened briefing photo wins. A feed photo fills the row when that picture is missing. */
    private static String firstPhoto(String briefingImage, String feedImage) {
        String briefing = ArticleFetchService.storyPhoto(briefingImage);
        return briefing != null ? briefing : ArticleFetchService.storyPhoto(feedImage);
    }

    private static Instant readInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
