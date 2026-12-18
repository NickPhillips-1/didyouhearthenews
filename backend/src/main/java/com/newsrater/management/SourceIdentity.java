package com.newsrater.management;

import com.newsrater.service.DomainUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The news source of a public article ({@code source_identity} in docs/management.md), first match wins:
 * the publisher whose collected copy has this URL; the publisher whose website is the article host or its
 * registrable domain; {@code outlet:<outlet_key>}; {@code domain:<domain>}. Publisher websites are cached
 * for 60 seconds.
 */
@Component
public class SourceIdentity {

    private static final Duration TTL = Duration.ofSeconds(60);

    private final JdbcTemplate jdbc;
    private volatile Directory directory;
    private volatile Instant loadedAt = Instant.EPOCH;

    public SourceIdentity(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Directory directory() {
        Directory current = directory;
        if (current == null || Instant.now().isAfter(loadedAt.plus(TTL))) {
            current = load();
            directory = current;
            loadedAt = Instant.now();
        }
        return current;
    }

    public void invalidate() {
        loadedAt = Instant.EPOCH;
    }

    private Directory load() {
        Map<String, String> byDomain = new HashMap<>();
        Map<String, List<String>> websites = new LinkedHashMap<>();
        jdbc.query("""
                SELECT publisher_code, LOWER(domain) AS domain
                FROM ingest.dim_publisher_domain
                ORDER BY publisher_code, domain
                """, rs -> {
            String code = rs.getString("publisher_code");
            String domain = rs.getString("domain");
            byDomain.putIfAbsent(domain, code);
            websites.computeIfAbsent(code, ignored -> new ArrayList<>()).add(domain);
        });
        Map<String, String> names = new HashMap<>();
        jdbc.query("""
                SELECT publisher_code, name FROM ingest.dim_publisher WHERE is_current = TRUE
                """, rs -> {
            names.put(rs.getString("publisher_code"), rs.getString("name"));
        });
        return new Directory(Map.copyOf(byDomain), Map.copyOf(names), websites);
    }

    /** Publisher websites and names, read together. */
    public record Directory(
            Map<String, String> publisherByDomain,
            Map<String, String> publisherNames,
            Map<String, List<String>> websites) {

        /**
         * {@code collectedPublisher} is the publisher whose collected copy has this URL, or null.
         * {@code domain} is the stored registrable domain of the public article.
         */
        public String identity(String collectedPublisher, String url, String domain, Long outletKey) {
            if (collectedPublisher != null && !collectedPublisher.isBlank()) {
                return collectedPublisher;
            }
            String host = url == null ? null : DomainUtil.publisherHost(url);
            if (host != null && publisherByDomain.containsKey(host)) {
                return publisherByDomain.get(host);
            }
            String registrable = domain != null ? domain.toLowerCase(Locale.ROOT)
                    : url == null ? null : DomainUtil.registrableDomain(url);
            if (registrable != null && publisherByDomain.containsKey(registrable)) {
                return publisherByDomain.get(registrable);
            }
            if (outletKey != null) {
                return "outlet:" + outletKey;
            }
            return "domain:" + (domain == null ? "unknown" : domain.toLowerCase(Locale.ROOT));
        }

        /** The name shown for an identity: publisher name, else the outlet name, else the domain. */
        public String name(String identity, String outletName, String domain) {
            if (identity == null) {
                return domain == null ? "Unknown" : domain;
            }
            if (identity.startsWith("outlet:")) {
                return outletName == null || outletName.isBlank() ? domain : outletName;
            }
            if (identity.startsWith("domain:")) {
                return identity.substring("domain:".length());
            }
            String name = publisherNames.get(identity);
            return name == null || name.isBlank() ? identity : name;
        }

        /** True when the identity is a collected news source rather than a catalog outlet or a bare domain. */
        public static boolean isPublisher(String identity) {
            return identity != null && !identity.startsWith("outlet:") && !identity.startsWith("domain:");
        }
    }
}
