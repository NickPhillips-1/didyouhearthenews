package com.newsrater.ingest;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Drops items outside U.S. national straight news before validation.
 * A miss is not stored and is not a REJECT. Opinion, the path denylist, and sports words
 * still apply when a section feed skips the positive signal or a politics path is required.
 * Spanish desk paths ({@code es}, {@code espanol}, {@code spanish}) are on that denylist.
 */
final class UsPoliticsScope {

    private static final Set<String> OPINION_SEGMENTS = Set.of(
            "opinion", "opinions", "editorial", "commentisfree");
    private static final Set<String> DENIED_SEGMENTS = Set.of(
            "sports", "entertainment", "lifestyle", "science", "technology", "tech",
            "food", "travel", "style", "games", "weather", "fashion", "horoscope",
            "crossword", "cooking", "local",
            "es", "espanol", "español", "spanish");
    private static final String[] SPORTS_WORDS = {
            "nfl", "nba", "mlb", "nhl", "quarterback", "touchdown", "playoff"
    };
    private static final String[] SIGNALS = {
            "justice department", "homeland security", "supreme court", "white house",
            "deportation", "immigration", "elections", "election", "politics",
            "congress", "pentagon", "senate", "scotus"
    };

    private UsPoliticsScope() {
    }

    static boolean keep(PreparedItem item, boolean sectionFeed, boolean politicsPath) {
        String url = item.canonicalUrl();
        String headline = item.headline();
        List<String> segments = segments(url);
        if (opinion(segments, headline) || denied(segments)) {
            return false;
        }
        if (sports(tokenize(headline), tokenize(pathOf(url)))) {
            return false;
        }
        if (politicsPath) {
            return segments.contains("politics");
        }
        if (sectionFeed) {
            return true;
        }
        return signal(tokenize(headline), tokenize(pathOf(url)));
    }

    private static boolean opinion(List<String> segments, String headline) {
        for (String segment : segments) {
            if (OPINION_SEGMENTS.contains(segment)) {
                return true;
            }
        }
        if (headline == null) {
            return false;
        }
        String trimmed = headline.stripLeading().toLowerCase(Locale.ROOT);
        return trimmed.startsWith("opinion:") || trimmed.startsWith("editorial:");
    }

    private static boolean denied(List<String> segments) {
        for (String segment : segments) {
            if (DENIED_SEGMENTS.contains(segment)
                    || segment.endsWith("-sports")
                    || "cnn-underscored".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sports(String headline, String path) {
        for (String word : SPORTS_WORDS) {
            if (contains(headline, word) || contains(path, word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean signal(String headline, String path) {
        for (String phrase : SIGNALS) {
            if (contains(headline, phrase) || contains(path, phrase)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(String haystack, String phrase) {
        return haystack.contains(" " + phrase + " ");
    }

    private static List<String> segments(String url) {
        String path = pathOf(url);
        if (path.isEmpty()) {
            return List.of();
        }
        List<String> segments = new ArrayList<>();
        for (String part : path.split("/")) {
            if (!part.isBlank()) {
                segments.add(part.toLowerCase(Locale.ROOT));
            }
        }
        return segments;
    }

    private static String pathOf(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            String path = URI.create(url.trim()).getPath();
            return path == null ? "" : path;
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    /** Whole words, with hyphens treated as spaces so {@code white-house} matches "white house". */
    private static String tokenize(String text) {
        if (text == null || text.isEmpty()) {
            return " ";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(" ");
        boolean spaced = true;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c == '-' || c == '_') {
                c = ' ';
            }
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
                spaced = false;
            } else if (!spaced) {
                sb.append(' ');
                spaced = true;
            }
        }
        if (sb.charAt(sb.length() - 1) != ' ') {
            sb.append(' ');
        }
        return sb.toString();
    }
}
