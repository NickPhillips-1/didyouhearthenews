package com.newsrater.ingest.fetch;

import com.newsrater.ingest.HeadlineText;
import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.RejectCodes;
import com.newsrater.service.ArticleFetchService;
import java.net.URI;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.jsoup.Jsoup;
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

    /** Headline text, with an escaped apostrophe stored as a character, capped at 4000. */
    static String headline(String value) {
        return cap(HeadlineText.plain(value), 4000);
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
                headline(headline),
                cap(excerpt, 4000),
                cap(imageUrl, 2000),
                cap(byline, 500),
                cap(body, 200_000),
                published,
                updated == null ? published : updated,
                reject);
    }

    /**
     * A story photo URL, or null for a blank, a tracking pixel, or a non-image type.
     * A blank type is accepted when the URL itself is not a known audio or video file.
     */
    static String storyImage(String raw, String type) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if (value.startsWith("data:") || value.startsWith("blob:")) {
            return null;
        }
        if (ArticleFetchService.isGenericImage(value) || nonImageFile(value)) {
            return null;
        }
        if (type != null && !type.isBlank()) {
            String kind = type.toLowerCase(Locale.ROOT);
            if (kind.startsWith("image/") || kind.equals("image")) {
                return value;
            }
            return null;
        }
        return value;
    }

    /** First real photo in this element, including an image tag stored as escaped HTML. */
    static String elementImage(Element container) {
        if (container == null) {
            return null;
        }
        for (Element candidate : container.select("img[src]")) {
            String src = storyImage(candidate.attr("src"), null);
            if (src != null) {
                return src;
            }
        }
        String html = container.text();
        if (html == null || !html.toLowerCase(Locale.ROOT).contains("<img")) {
            return null;
        }
        for (Element candidate : Jsoup.parse(html).select("img[src]")) {
            String src = storyImage(candidate.attr("src"), null);
            if (src != null) {
                return src;
            }
        }
        return null;
    }

    private static boolean nonImageFile(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        int query = lower.indexOf('?');
        String path = query >= 0 ? lower.substring(0, query) : lower;
        return path.endsWith(".mp3")
                || path.endsWith(".mp4")
                || path.endsWith(".m4a")
                || path.endsWith(".m3u8")
                || path.endsWith(".mpeg")
                || path.endsWith(".mov");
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
