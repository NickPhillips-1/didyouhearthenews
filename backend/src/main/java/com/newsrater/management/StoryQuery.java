package com.newsrater.management;

import java.time.Instant;
import java.util.Set;

/** Stories page filters. {@code ids} narrows to story ids (the front page). Page is zero-based. */
public record StoryQuery(
        String filter,
        String q,
        String sort,
        String order,
        Instant from,
        Instant to,
        String source,
        Set<Long> ids,
        int page,
        int size) {
}
