package com.newsrater.ingest;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One transaction nulls fact text that no other live bridge still hashes,
 * points {@code permission_key} at a remaining grant or null, and deletes retained bytes.
 */
@Service
public class IngestPurge {

    private final JdbcTemplate jdbc;
    private final IngestAudit audit;

    public IngestPurge(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.audit = new IngestAudit(jdbc);
    }

    @Transactional
    public void purgeExpired() {
        List<Long> ids = jdbc.queryForList("""
                SELECT permission_key FROM ingest.dim_permission
                WHERE is_current = TRUE AND expires_at IS NOT NULL AND expires_at <= ?
                """, Long.class, SqlTime.ts(Instant.now()));
        for (Long id : ids) {
            purgePermission(id);
        }
    }

    @Transactional
    public void purgePermission(long permissionKey) {
        Instant now = Instant.now();
        List<Long> articles = jdbc.queryForList("""
                SELECT article_key FROM ingest.fact_article WHERE permission_key = ?
                UNION
                SELECT article_key FROM ingest.bridge_article_source WHERE permission_key = ?
                """, Long.class, permissionKey, permissionKey);
        for (Long articleKey : articles) {
            purgeArticle(articleKey, permissionKey, now);
        }
        jdbc.update("DELETE FROM ingest.raw_payload WHERE permission_key = ?", permissionKey);
    }

    private void purgeArticle(long articleKey, long permissionKey, Instant now) {
        TextRow fact = jdbc.queryForObject("""
                SELECT headline, excerpt, image_url, byline, body, permission_key
                FROM ingest.fact_article WHERE article_key = ?
                """,
                (rs, n) -> new TextRow(
                        rs.getString("headline"),
                        rs.getString("excerpt"),
                        rs.getString("image_url"),
                        rs.getString("byline"),
                        rs.getString("body"),
                        rs.getObject("permission_key", Long.class)),
                articleKey);
        if (fact == null) {
            return;
        }
        List<Hashes> live = jdbc.query("""
                SELECT b.permission_key, b.headline_hash, b.excerpt_hash, b.image_url_hash, b.byline_hash, b.body_hash
                FROM ingest.bridge_article_source b
                JOIN ingest.dim_permission p ON p.permission_key = b.permission_key
                WHERE b.article_key = ?
                  AND b.permission_key <> ?
                  AND p.is_current = TRUE
                  AND (p.expires_at IS NULL OR p.expires_at > ?)
                """,
                (rs, n) -> new Hashes(
                        rs.getLong("permission_key"),
                        rs.getString("headline_hash"),
                        rs.getString("excerpt_hash"),
                        rs.getString("image_url_hash"),
                        rs.getString("byline_hash"),
                        rs.getString("body_hash")),
                articleKey, permissionKey, SqlTime.ts(now));
        Map<String, String> removed = new LinkedHashMap<>();
        String headline = keep(fact.headline(), live, HashField.HEADLINE) ? fact.headline() : null;
        String excerpt = keep(fact.excerpt(), live, HashField.EXCERPT) ? fact.excerpt() : null;
        String imageUrl = keep(fact.imageUrl(), live, HashField.IMAGE) ? fact.imageUrl() : null;
        String byline = keep(fact.byline(), live, HashField.BYLINE) ? fact.byline() : null;
        String body = keep(fact.body(), live, HashField.BODY) ? fact.body() : null;
        if (!Objects.equals(headline, fact.headline())) {
            removed.put("headline", fact.headline());
        }
        if (!Objects.equals(excerpt, fact.excerpt())) {
            removed.put("excerpt", fact.excerpt());
        }
        if (!Objects.equals(imageUrl, fact.imageUrl())) {
            removed.put("image_url", fact.imageUrl());
        }
        if (!Objects.equals(byline, fact.byline())) {
            removed.put("byline", fact.byline());
        }
        if (!Objects.equals(body, fact.body())) {
            removed.put("body", fact.body());
        }
        boolean anyText = headline != null || excerpt != null || imageUrl != null || byline != null || body != null;
        Long nextGrant = anyText && !live.isEmpty() ? live.get(0).permissionKey() : null;
        if (removed.isEmpty() && Objects.equals(nextGrant, fact.permissionKey())
                && !Objects.equals(fact.permissionKey(), permissionKey)) {
            return;
        }
        if (Objects.equals(fact.permissionKey(), permissionKey) || !removed.isEmpty()) {
            jdbc.update("""
                    UPDATE ingest.fact_article
                    SET headline = ?, excerpt = ?, image_url = ?, byline = ?, body = ?,
                        permission_key = ?,
                        updated_at = ?, updated_by = 'ingest', record_version = record_version + 1
                    WHERE article_key = ?
                    """,
                    headline, excerpt, imageUrl, byline, body, nextGrant, SqlTime.ts(now), articleKey);
            for (var entry : removed.entrySet()) {
                audit.write("ingest.fact_article", articleKey, "PURGE", entry.getKey(), entry.getValue(),
                        now, null, null);
            }
        }
    }

    private static boolean keep(String value, List<Hashes> live, HashField field) {
        if (value == null) {
            return false;
        }
        String hash = ContentHash.sha256(value);
        for (Hashes row : live) {
            if (Objects.equals(hash, field.of(row))) {
                return true;
            }
        }
        return false;
    }

    private record TextRow(String headline, String excerpt, String imageUrl, String byline, String body,
                           Long permissionKey) {
    }

    private record Hashes(long permissionKey, String headline, String excerpt, String image, String byline,
                          String body) {
    }

    private enum HashField {
        HEADLINE, EXCERPT, IMAGE, BYLINE, BODY;

        String of(Hashes hashes) {
            return switch (this) {
                case HEADLINE -> hashes.headline();
                case EXCERPT -> hashes.excerpt();
                case IMAGE -> hashes.image();
                case BYLINE -> hashes.byline();
                case BODY -> hashes.body();
            };
        }
    }
}
