package com.newsrater.ingest.fetch;

import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.RejectCodes;
import java.net.URI;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.jsoup.nodes.Element;

final class FeedTexts {

    private FeedTexts() {
    }

    static String text(Element parent, String tag) {
        Element child = parent.selectFirst(tag);
        if (child == null) {
            return null;
        }
        String value = child.text();
        return value == null || value.isBlank() ? null : value.trim();
    }

    static String cap(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    static String absolute(String raw, String base) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(raw.trim());
            if (uri.getHost() == null && base != null) {
                uri = URI.create(base).resolve(raw.trim());
            }
            if (uri.getHost() == null || uri.getScheme() == null) {
                return null;
            }
            if (!uri.getScheme().equalsIgnoreCase("http") && !uri.getScheme().equalsIgnoreCase("https")) {
                return null;
            }
            String value = uri.toString();
            return value.length() > 2000 ? null : value;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Instant timestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            return Instant.parse(value);
        } catch (RuntimeException ignored) {
            // RSS pubDate is not ISO-8601.
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static PreparedItem item(String dedup, String link, String base, String headline, String excerpt,
                             String imageUrl, String byline, String body, Instant published, Instant updated) {
        String absolute = absolute(link, base);
        boolean broken = link != null && !link.isBlank() && absolute == null;
        String key = dedup == null || dedup.isBlank() ? absolute : dedup.trim();
        String reject = null;
        if (key == null || key.isBlank()) {
            reject = RejectCodes.MISSING_IDENTITY;
        } else if (broken) {
            reject = RejectCodes.BROKEN_URL;
        }
        return new PreparedItem(
                key,
                reject == null ? absolute : null,
                cap(headline, 4000),
                cap(excerpt, 4000),
                cap(imageUrl, 2000),
                cap(byline, 500),
                cap(body, 200_000),
                published,
                updated == null ? published : updated,
                reject);
    }

    static String childEnding(Element parent, String suffix) {
        for (Element child : parent.children()) {
            String name = child.tagName().toLowerCase(Locale.ROOT);
            if (name.equals(suffix) || name.endsWith(":" + suffix)) {
                String value = child.text();
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
        }
        return null;
    }
}
