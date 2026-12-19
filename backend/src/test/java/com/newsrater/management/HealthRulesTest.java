package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Health rules stay null without a sample and do not average percentiles. */
class HealthRulesTest {

    @Test
    void aSmallFailureSampleIsDelayedAndAPausedStepStaysPaused() {
        assertThat(HealthRules.ratioStatus("WORKING", 10, 1)).isEqualTo("DELAYED");
        assertThat(HealthRules.ratioStatus("WORKING", 100, 2)).isEqualTo("FAILED");
        assertThat(HealthRules.ratioStatus("WORKING", 100, 1)).isEqualTo("WORKING");
        assertThat(HealthRules.ratioStatus("WORKING", 0, 0)).isEqualTo("WORKING");
        assertThat(HealthRules.ratioStatus("PAUSED", 0, 5)).isEqualTo("PAUSED");
    }

    @Test
    void errorRateIsNullWhenNothingWasAttempted() {
        assertThat(HealthRules.errorRate(null, 0L)).isNull();
        assertThat(HealthRules.errorRate(0L, 0L)).isNull();
        assertThat(HealthRules.errorRate(3L, 1L)).isEqualTo(0.25);
    }

    @Test
    void percentilesNeedTwentyMeasurementsAndAreNotAnAverageOfGroups() {
        List<Long> few = new ArrayList<>();
        for (long value = 1; value <= 19; value++) {
            few.add(value);
        }
        assertThat(HealthRules.percentiles(few).p95()).isNull();
        assertThat(HealthRules.percentiles(few).sample()).isEqualTo(19);

        List<Long> low = new ArrayList<>();
        List<Long> high = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            low.add(1L);
            high.add(100L);
        }
        double averaged = (HealthRules.percentiles(low).p95() + HealthRules.percentiles(high).p95()) / 2;
        List<Long> pooled = new ArrayList<>();
        pooled.addAll(low);
        pooled.addAll(high);
        assertThat(HealthRules.percentiles(pooled).p95()).isNotEqualTo(averaged);
        assertThat(HealthRules.percentiles(pooled).sample()).isEqualTo(40);
    }

    @Test
    void overallStatusFollowsCriticalFailuresAndRefusesAStaleCheck() {
        assertThat(HealthRules.overall(List.of(signal("DATABASE", "WORKING", true), signal("COLLECTION", "WAITING_FOR_DATA", true)), true))
                .isEqualTo("OPERATIONAL");
        assertThat(HealthRules.overall(List.of(signal("DATABASE", "WORKING", true), signal("COLLECTION", "PAUSED", true)), true))
                .isEqualTo("DEGRADED");
        assertThat(HealthRules.overall(List.of(signal("DATABASE", "WORKING", true), signal("COLLECTION", "FAILED", true)), true))
                .isEqualTo("PARTIAL_OUTAGE");
        assertThat(HealthRules.overall(List.of(
                signal("DATABASE", "WORKING", true),
                signal("COLLECTION", "FAILED", true),
                signal("GROUPING", "FAILED", true)), true)).isEqualTo("MAJOR_OUTAGE");
        assertThat(HealthRules.overall(List.of(signal("DATABASE", "FAILED", true), signal("COLLECTION", "WORKING", true)), false))
                .isEqualTo("MAJOR_OUTAGE");
        assertThat(HealthRules.overall(List.of(signal("DATABASE", "WORKING", true), signal("COLLECTION", "WORKING", true)), false))
                .isEqualTo("UNKNOWN");
        assertThat(HealthRules.overall(List.of(), true)).isEqualTo("UNKNOWN");
    }

    private static HealthRules.Signal signal(String code, String status, boolean critical) {
        return new HealthRules.Signal(code, status, critical);
    }
}
