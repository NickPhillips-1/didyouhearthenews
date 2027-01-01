package com.newsrater.service;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reader catalog is Technology, Economy, Business, Politics, and Media. A headline
 * stays when no retired-desk keyword is at least as long as its longest catalog
 * keyword. Headlines with no keyword on either list stay. The same keywords
 * live in {@code frontend/src/app/topics.ts}.
 */
public final class CatalogDesk {

    static final String[] CATALOG = {
            "artificial intelligence", "generative ai", "machine learning", "large language",
            "openai", "chatgpt", "anthropic", "gemini", "llm", "a.i.", "ai",
            "software", "computing", "cloud computing", "open source", "developer", "operating system",
            "robotics", "robot", "automation", "humanoid",
            "cybersecurity", "cyberattack", "ransomware", "data breach", "privacy", "hacker", "hacking",
            "semiconductor", "semiconductors", "chipmaker", "tsmc", "foundry",
            "quantum computing", "quantum computer", "qubit",
            "space technology", "spacecraft", "satellite", "spacex", "nasa", "rocket launch",
            "biotechnology", "biotech", "longevity", "crispr", "gene editing",
            "emerging technology", "emerging tech",
            "technology regulation", "tech regulation", "ai regulation", "tech antitrust",
            "us economy", "u.s. economy", "american economy", "gdp", "gross domestic",
            "federal reserve", "interest rate", "interest rates", "jerome powell", "fomc",
            "rate cut", "rate hike", "fed",
            "inflation", "cost of living", "consumer price", "consumer prices", "cpi",
            "employment", "unemployment", "wages", "jobs report", "jobless claims", "jobless", "payrolls", "payroll",
            "stock market", "stocks", "nasdaq", "s&p", "dow jones", "wall street",
            "housing market", "home prices", "mortgage rates", "mortgage",
            "national debt", "government spending", "budget deficit", "treasury",
            "cryptocurrency", "crypto", "blockchain",
            "bitcoin", "digital asset", "digital assets",
            "financial regulation", "securities and exchange", "banking regulation",
            "startup", "startups", "entrepreneurship", "entrepreneur",
            "venture capital", "fundraising", "series a", "series b",
            "big tech", "apple", "google", "microsoft", "amazon", "alphabet", "nvidia",
            "corporate strategy",
            "merger", "mergers", "acquisition", "acquisitions",
            "ipo", "ipos", "initial public offering",
            "earnings", "quarterly results", "quarterly earnings",
            "chief executive", "executive change", "ceo",
            "e-commerce", "ecommerce", "consumer trend", "consumer trends", "retail sales",
            "emerging industry", "emerging industries",
            "congress", "white house", "senate",
            "election", "elections", "campaign", "democrat", "republican", "trump",
            "politics", "supreme court", "scotus", "immigration", "deportation",
            "justice department", "pentagon", "homeland security",
            "movie", "movies", "film", "films", "cinema", "box office",
            "television", "tv show", "tv shows", "tv series", "sitcom",
            "streaming service", "netflix", "disney+", "hulu", "max series",
            "hollywood", "movie studio", "film studio", "showrunner",
            "oscar", "oscars", "emmy", "emmys", "academy award", "academy awards"
    };

    static final String[] RETIRED = {
            "new music", "music", "album", "albums", "single release",
            "concert", "concerts", "concert tour", "world tour", "festival lineup",
            "billboard", "music chart", "music charts", "spotify", "streaming numbers",
            "singer", "rapper", "musician", "music artist",
            "music industry", "record label", "record labels", "music business",
            "grammy", "grammys", "music award", "music awards",
            "health", "hospital", "vaccine", "fda", "drug",
            "opinion", "editorial", "columnist", "commentary", "op-ed", "oped",
            "science", "research", "scientist", "mars", "biology", "genome",
            "climate", "warming", "wildfire", "pollution", "emission",
            "war", "ukraine", "gaza", "israel", "nato",
            "nfl", "nba", "mlb", "nhl", "football", "basketball", "baseball", "soccer",
            "olympic", "championship",
            "school", "university", "college", "student", "campus", "education",
            "restaurant", "recipe", "chef", "travel", "airline", "hotel", "fashion", "style",
            "crossword", "horoscope"
    };

    private static final String[] MUSIC_PUBLISHERS = {
            "billboard.com", "pitchfork.com", "rollingstone.com"
    };

    private CatalogDesk() {
    }

    public static boolean excluded(String title) {
        int retired = longest(title, RETIRED);
        return retired > 0 && retired >= longest(title, CATALOG);
    }

    /** Billboard, Pitchfork, and Rolling Stone stay out even when the headline has no music keyword. */
    public static boolean musicPublisher(String url) {
        for (String domain : MUSIC_PUBLISHERS) {
            if (DomainUtil.matchesPublisherDomain(url, domain)) {
                return true;
            }
        }
        return false;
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
