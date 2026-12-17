package com.newsrater.ingest;

import org.jsoup.parser.Parser;

/**
 * A headline with feed escapes turned into characters.
 * A news sitemap often stores an apostrophe as {@code &amp;#039;}, which XML
 * decoding leaves as {@code &#039;}.
 */
public final class HeadlineText {

    private HeadlineText() {
    }

    public static String plain(String value) {
        if (value == null || value.isEmpty() || value.indexOf('&') < 0) {
            return value;
        }
        String current = value;
        for (int pass = 0; pass < 2; pass++) {
            String decoded = Parser.unescapeEntities(current, false);
            if (decoded.equals(current)) {
                return decoded;
            }
            current = decoded;
        }
        return current;
    }
}
