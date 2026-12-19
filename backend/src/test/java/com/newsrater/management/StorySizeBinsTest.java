package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story-size bars count groups. They do not invent an accuracy. */
class StorySizeBinsTest {

    @Test
    void emptyGroupsProduceNoBars() {
        assertThat(StorySizeBins.of(List.of())).isEmpty();
        assertThat(StorySizeBins.of(null)).isEmpty();
    }

    @Test
    void sizesLandInTheDocumentedBars() {
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        List<MonitoringStore.Cohort> cohorts = List.of(
                cohort(1, 1, at),
                cohort(2, 2, at),
                cohort(3, 3, at),
                cohort(4, 5, at),
                cohort(5, 8, at),
                cohort(6, 14, at),
                cohort(7, 30, at));

        assertThat(StorySizeBins.of(cohorts))
                .extracting(bin -> bin.code() + ":" + bin.stories())
                .containsExactly("ONE:1", "TWO_TO_THREE:2", "FOUR_TO_FIVE:1", "SIX_TO_TEN:1",
                        "ELEVEN_TO_TWENTY:1", "TWENTY_ONE_PLUS:1");
    }

    private static MonitoringStore.Cohort cohort(long event, int size, Instant at) {
        return new MonitoringStore.Cohort(event, at, size, 1);
    }
}
