package com.newsrater.ingest;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Canonical article URL, applied before the publisher unique key.
 * Scheme is https, the host is lowercased, a leading www is removed, the fragment is dropped,
 * one trailing slash and a trailing {@code /index.html} are dropped, and tracking parameters are removed.
 */
public final class CanonicalUrls {

    private static final Set<String> DROPPED_PARAMS = Set.of(
            "fbclid", "gclid", "mc_cid", "mc_eid", "smid", "intcmp", "at_medium", "at_campaign");

    private CanonicalUrls() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
        String host = uri.getHost();
        if (host == null) {
            return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.startsWith("www.")) {
            host = host.substring(4);
        }
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.endsWith("/index.html")) {
            path = path.substring(0, path.length() - "/index.html".length());
        }
        if ("/".equals(path)) {
            path = "";
        }
        String query = filterQuery(uri.getRawQuery());
        StringBuilder out = new StringBuilder("https://").append(host);
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            out.append(':').append(port);
        }
        out.append(path);
        if (query != null) {
            out.append('?').append(query);
        }
        return out.toString();
    }

    private static String filterQuery(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        StringBuilder kept = new StringBuilder();
        for (String part : raw.split("&", -1)) {
            if (part.isEmpty()) {
                continue;
            }
            String name = part;
            int eq = part.indexOf('=');
            if (eq >= 0) {
                name = part.substring(0, eq);
            }
            String decoded = decode(name).toLowerCase(Locale.ROOT);
            if (DROPPED_PARAMS.contains(decoded) || decoded.startsWith("utm_")) {
                continue;
            }
            if (!kept.isEmpty()) {
                kept.append('&');
            }
            kept.append(part);
        }
        return kept.isEmpty() ? null : kept.toString();
    }

    private static String decode(String name) {
        try {
            return URLDecoder.decode(name, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return name;
        }
    }
}
