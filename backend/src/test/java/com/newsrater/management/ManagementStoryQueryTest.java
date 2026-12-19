package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.BiasDistributionDto;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Story search matches the headline text and an exact story id or ref. */
class ManagementStoryQueryTest {

    @Test
    void searchMatchesHeadlineSourceAndExactStoryId() {
        ManagementIndex.Entry entry = new ManagementIndex.Entry(
                "s12",
                12L,
                null,
                "Farm bill",
                "MANUAL",
                "PUBLISHED",
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-02T00:00:00Z"),
                List.of(),
                1,
                1,
                0,
                0,
                0,
                Set.of(),
                new BiasDistributionDto(0, 0, 0, 1, 0, 0, 0, 0),
                "farm bill\nreuters headline\nreuters");

        assertThat(ManagementStoryService.matchesQuery(entry, "farm")).isTrue();
        assertThat(ManagementStoryService.matchesQuery(entry, "reuters")).isTrue();
        assertThat(ManagementStoryService.matchesQuery(entry, "12")).isTrue();
        assertThat(ManagementStoryService.matchesQuery(entry, "s12")).isTrue();
        assertThat(ManagementStoryService.matchesQuery(entry, "99")).isFalse();
        assertThat(ManagementStoryService.matchesQuery(entry, "s99")).isFalse();
    }
}
