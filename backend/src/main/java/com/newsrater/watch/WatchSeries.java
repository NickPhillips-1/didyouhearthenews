package com.newsrater.watch;

import java.util.List;

/**
 * One curated series. {@code titleIncludes} is an OR.
 * {@code titleExcludes} drops promos and interviews that share the series phrase.
 * A case-sensitive include keeps a social cut whose title is the same words in lowercase.
 */
public record WatchSeries(
        String code,
        String name,
        List<String> feedUrls,
        List<String> titleIncludes,
        List<String> titleExcludes,
        boolean caseSensitive
) {
}
