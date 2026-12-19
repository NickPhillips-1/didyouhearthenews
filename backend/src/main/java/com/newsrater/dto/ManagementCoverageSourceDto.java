package com.newsrater.dto;

/**
 * One news source in the current scope. identity is the stable source key. sourceCode is set when
 * identity is a collected publisher. lean is the publication rating, null when unrated. share is
 * this source's articles as a precise percent of articles in scope.
 */
public record ManagementCoverageSourceDto(
        String identity,
        String name,
        String sourceCode,
        String lean,
        int articles,
        Double share,
        int stories,
        boolean rated
) {
}
