package com.newsrater.service;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sports, Entertainment, Education, and Lifestyle left the reader catalog.
 * A headline belongs to one of them when its longest keyword is longer than every
 * keyword on a desk that is still listed. Ties stay with the remaining desk.
 * The same keywords live in {@code frontend/src/app/topics.ts}.
 */
public final class LifeDesk {

    private static final String[] LIFE = {
            "nfl", "nba", "mlb", "nhl", "football", "basketball", "baseball", "soccer",
            "olympic", "championship",
            "movie", "film", "hollywood", "television", "music", "album", "concert",
            "oscar", "grammy", "emmy",
            "school", "university", "college", "student", "campus", "education",
            "restaurant", "recipe", "chef", "travel", "airline", "hotel", "fashion", "style"
    };

    private static final String[] NEWS = {
            "congress", "white house", "federal", "senate", "america",
            "election", "campaign", "vote", "voting", "democrat", "republican", "trump",
            "war", "ukraine", "gaza", "china", "europe", "israel", "nato",
            "market", "stock", "inflation", "company", "bank", "trade", "economy",
            "ai", "apple", "google", "software", "tech",
            "health", "hospital", "vaccine", "fda", "drug",
            "opinion", "editorial", "columnist", "commentary", "op-ed", "oped",
            "science", "research", "scientist", "nasa", "space", "mars", "biology", "genome",
            "climate", "warming", "wildfire", "pollution", "emission"
    };

    private LifeDesk() {
    }

    public static boolean excluded(String title) {
        return longest(title, LIFE) > longest(title, NEWS);
    }

    private static int longest(String title, String[] keywords) {
        if (title == null || title.isBlank()) {
            return 0;
        }
        String haystack = title.toLowerCase(Locale.ROOT);
        int best = 0;
        for (String keyword : keywords) {
            if (keyword.length() > best && contains(haystack, keyword)) {
                best = keyword.length();
            }
        }
        return best;
    }

    /** Short tokens are whole words, so "ai" does not match "against". */
    private static boolean contains(String haystack, String keyword) {
        if (keyword.length() <= 3) {
            return Pattern.compile("(?:^|[^a-z0-9])" + Pattern.quote(keyword) + "(?:$|[^a-z0-9])")
                    .matcher(haystack)
                    .find();
        }
        return haystack.contains(keyword);
    }
}
