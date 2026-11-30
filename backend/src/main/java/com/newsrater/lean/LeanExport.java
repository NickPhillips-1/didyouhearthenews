package com.newsrater.lean;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.newsrater.ingest.ContentHash;
import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.nio.file.Path;

/** Reads the ingest headline window and writes the audit file plus the blind packet. */
final class LeanExport {

    private LeanExport() {
    }

    static void export(Connection conn, LocalDate from, LocalDate to, Path audit, Path blind) throws SQLException {
        if (from.isAfter(to)) {
            throw new LeanException(1, "from is after to");
        }
        List<LeanDb.ExportedSample> samples = collect(conn, from, to);
        for (LeanDb.ExportedSample sample : samples) {
            LeanDb.upsertExportedSample(conn, sample);
        }
        List<ObjectNode> auditLines = new ArrayList<>();
        List<ObjectNode> blindLines = new ArrayList<>();
        for (LeanDb.ExportedSample sample : samples) {
            auditLines.add(auditLine(sample));
            if (!sample.eligible()) {
                continue;
            }
            for (LeanDb.SnapshotArticle article : sample.articles()) {
                blindLines.add(blindLine(sample.sampleCode(), article));
            }
        }
        blindLines.sort(Comparator
                .comparing((ObjectNode node) -> node.get(LeanJson.SAMPLE_CODE).asText())
                .thenComparingLong(node -> node.get(LeanJson.ARTICLE_KEY).asLong()));
        LeanJson.writeLines(audit, auditLines);
        LeanJson.writeLines(blind, blindLines);
    }

    private static List<LeanDb.ExportedSample> collect(Connection conn, LocalDate from, LocalDate to)
            throws SQLException {
        Map<String, Integer> domainsByPublisher = new HashMap<>();
        Map<String, SampleBuild> builds = new TreeMap<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT publisher_code, domain FROM ingest.dim_publisher_domain");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String publisher = rs.getString(1);
                String domain = rs.getString(2);
                domainsByPublisher.merge(publisher, 1, Integer::sum);
                builds.computeIfAbsent(domain, SampleBuild::new).publishers.add(publisher);
            }
        }
        int fromKey = dateKey(from);
        int toKey = dateKey(to);
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT d.domain, d.publisher_code, a.canonical_url, a.article_key,
                       f.headline, f.published_at, f.published_date_key,
                       b.source_code, b.headline_hash
                FROM ingest.fact_article f
                JOIN ingest.dim_article a ON a.article_key = f.article_key
                JOIN ingest.dim_publisher_domain d ON d.publisher_code = a.publisher_code
                LEFT JOIN ingest.bridge_article_source b ON b.article_key = a.article_key
                WHERE f.headline IS NOT NULL
                  AND f.published_date_key IS NOT NULL
                  AND f.published_date_key BETWEEN ? AND ?
                  AND a.canonical_url IS NOT NULL
                """)) {
            ps.setInt(1, fromKey);
            ps.setInt(2, toKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String domain = rs.getString("domain");
                    String publisher = rs.getString("publisher_code");
                    int domains = domainsByPublisher.getOrDefault(publisher, 1);
                    if (domains > 1 && !hostMatches(rs.getString("canonical_url"), domain)) {
                        continue;
                    }
                    // The bridge hash is read so the join stays on that column. The snapshot stores a fresh hash.
                    rs.getString("headline_hash");
                    long articleKey = rs.getLong("article_key");
                    String headline = rs.getString("headline");
                    OffsetDateTime publishedAt = rs.getObject("published_at", OffsetDateTime.class);
                    int publishedDateKey = rs.getInt("published_date_key");
                    SampleBuild build = builds.computeIfAbsent(domain, SampleBuild::new);
                    build.publishers.add(publisher);
                    ArticleAcc article = build.articles.computeIfAbsent(articleKey, key -> new ArticleAcc(
                            key,
                            headline,
                            publishedAt,
                            publishedDateKey,
                            publisher));
                    String source = rs.getString("source_code");
                    if (source != null) {
                        article.sources.add(source);
                    }
                }
            }
        }
        List<LeanDb.ExportedSample> samples = new ArrayList<>();
        for (SampleBuild build : builds.values()) {
            samples.add(build.toSample(conn, from, to));
        }
        return samples;
    }

    private static ObjectNode auditLine(LeanDb.ExportedSample sample) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.SAMPLE_CODE, sample.sampleCode());
        node.put(LeanJson.DOMAIN, sample.domain());
        node.put(LeanJson.PUBLISHER_CODE, sample.publisherCode());
        ArrayNode sources = node.putArray(LeanJson.SOURCE_CODES);
        ArrayNode keys = node.putArray(LeanJson.ARTICLE_KEYS);
        ArrayNode timestamps = node.putArray(LeanJson.TIMESTAMPS);
        ArrayNode articles = node.putArray(LeanJson.ARTICLES);
        TreeSet<String> sourceCodes = new TreeSet<>();
        for (LeanDb.SnapshotArticle article : sample.articles()) {
            keys.add(article.articleKey());
            if (article.publishedAt() == null) {
                timestamps.addNull();
            } else {
                timestamps.add(article.publishedAt().toInstant().toString());
            }
            articles.add(articleNode(article));
            for (String source : readSources(article.sourceCodes())) {
                sourceCodes.add(source);
            }
        }
        for (String source : sourceCodes) {
            sources.add(source);
        }
        node.put(LeanJson.ALREADY_IN_SEED_CATALOG, sample.alreadyInSeedCatalog());
        node.put(LeanJson.ELIGIBLE, sample.eligible());
        node.put(LeanJson.WINDOW_START, sample.windowStart().toString());
        node.put(LeanJson.WINDOW_END, sample.windowEnd().toString());
        node.put(LeanJson.SELECTION_ASSESSED, false);
        node.putNull(LeanJson.LARGEST_EVENT_SHARE);
        return node;
    }

    private static ObjectNode articleNode(LeanDb.SnapshotArticle article) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.ARTICLE_KEY, article.articleKey());
        node.put(LeanJson.HEADLINE, article.headline());
        if (article.publishedAt() == null) {
            node.putNull(LeanJson.PUBLISHED_AT);
        } else {
            node.put(LeanJson.PUBLISHED_AT, article.publishedAt().toInstant().toString());
        }
        node.put(LeanJson.PUBLISHED_DATE_KEY, article.publishedDateKey());
        node.put(LeanJson.HEADLINE_HASH, article.headlineHash());
        return node;
    }

    private static ObjectNode blindLine(String sampleCode, LeanDb.SnapshotArticle article) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.SAMPLE_CODE, sampleCode);
        node.put(LeanJson.ARTICLE_KEY, article.articleKey());
        node.put(LeanJson.HEADLINE, article.headline());
        if (article.publishedAt() == null) {
            node.putNull(LeanJson.PUBLISHED_AT);
        } else {
            node.put(LeanJson.PUBLISHED_AT, article.publishedAt().toInstant().toString());
        }
        return node;
    }

    private static List<String> readSources(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> sources = new ArrayList<>();
            for (var node : LeanJson.JSON.readTree(json)) {
                if (node.isTextual()) {
                    sources.add(node.asText());
                }
            }
            return sources;
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static int dateKey(LocalDate date) {
        return date.getYear() * 10_000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    private static boolean hostMatches(String url, String domain) {
        String host = host(url);
        String needle = domain.toLowerCase(Locale.ROOT);
        return host.equals(needle) || host.endsWith("." + needle);
    }

    private static String host(String url) {
        try {
            String candidate = url.trim();
            if (!candidate.contains("://")) {
                candidate = "https://" + candidate;
            }
            String host = URI.create(candidate).getHost();
            if (host == null) {
                return "";
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException | NullPointerException e) {
            return "";
        }
    }

    private static final class SampleBuild {
        final String domain;
        final TreeSet<String> publishers = new TreeSet<>();
        final TreeMap<Long, ArticleAcc> articles = new TreeMap<>();

        SampleBuild(String domain) {
            this.domain = domain;
        }

        LeanDb.ExportedSample toSample(Connection conn, LocalDate from, LocalDate to) throws SQLException {
            TreeSet<Integer> dates = new TreeSet<>();
            List<LeanDb.SnapshotArticle> snapshots = new ArrayList<>();
            for (ArticleAcc article : articles.values()) {
                dates.add(article.publishedDateKey);
                snapshots.add(article.snapshot());
            }
            int headlines = snapshots.size();
            int distinctDates = dates.size();
            boolean eligible = headlines >= 8 && distinctDates >= 2;
            return new LeanDb.ExportedSample(
                    LeanDb.sampleCode(domain, from, to),
                    domain,
                    String.join(",", publishers),
                    from,
                    to,
                    headlines,
                    distinctDates,
                    eligible,
                    gateReason(headlines, distinctDates),
                    LeanDb.alreadyInSeedCatalog(conn, domain),
                    snapshots);
        }

        private static String gateReason(int headlines, int dates) {
            if (headlines >= 8 && dates >= 2) {
                return null;
            }
            if (headlines == 0) {
                return "empty";
            }
            if (dates < 2) {
                return "one_date";
            }
            return "below_minimum";
        }
    }

    private static final class ArticleAcc {
        final long articleKey;
        final String headline;
        final OffsetDateTime publishedAt;
        final int publishedDateKey;
        final String publisherCode;
        final TreeSet<String> sources = new TreeSet<>();

        ArticleAcc(long articleKey, String headline, OffsetDateTime publishedAt, int publishedDateKey,
                   String publisherCode) {
            this.articleKey = articleKey;
            this.headline = headline;
            this.publishedAt = publishedAt;
            this.publishedDateKey = publishedDateKey;
            this.publisherCode = publisherCode;
        }

        LeanDb.SnapshotArticle snapshot() {
            String sourceJson;
            try {
                sourceJson = LeanJson.JSON.writeValueAsString(new ArrayList<>(sources));
            } catch (JsonProcessingException e) {
                throw new LeanException(1, "could not store source codes");
            }
            return new LeanDb.SnapshotArticle(
                    articleKey,
                    headline,
                    ContentHash.sha256(headline),
                    publisherCode,
                    sourceJson,
                    publishedAt,
                    publishedDateKey);
        }
    }
}
