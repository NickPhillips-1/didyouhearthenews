package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The status rules for a change in performance, with no database: Working normally, Worth checking,
 * Needs attention, and More data needed, plus the sustained rule that keeps one busy day from raising
 * an alarm. Thresholds are the configured starting values from requirements section 10.
 */
class DriftDetectorStatusTest {

    private static MonitoringSettings settings() {
        MonitoringSettings settings = new MonitoringSettings();
        settings.setCurrentDays(7);
        settings.setBaselineDays(28);
        settings.setSustainedDays(3);
        settings.setSustainedWindow(4);
        settings.setMinCohortStories(30);
        return settings;
    }

    private static DriftDetector.Reading reading(
            String code, Double current, Double baseline, long sample, boolean enough, Double... days) {
        return new DriftDetector.Reading(code, current, null, sample, baseline, null, sample,
                new ArrayList<>(Arrays.asList(days)), enough);
    }

    @Test
    void aMetricInsideItsThresholdIsWorkingNormally() {
        DriftDetector.Reading reading = reading("single_article_share", 0.28, 0.24, 120, true,
                0.26, 0.27, 0.28, 0.29);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("NORMAL");
    }

    @Test
    void aOneDaySpikeIsOnlyWorthChecking() {
        // The window crosses ten points, but only the newest complete day does.
        DriftDetector.Reading reading = reading("single_article_share", 0.42, 0.24, 120, true,
                0.25, 0.26, 0.24, 0.95);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("WORTH_CHECKING");
    }

    @Test
    void aSustainedChangeNeedsAttention() {
        DriftDetector.Reading reading = reading("single_article_share", 0.42, 0.24, 120, true,
                0.25, 0.40, 0.44, 0.45);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void tooFewSamplesAsksForMoreDataInsteadOfAlerting() {
        DriftDetector.Reading reading = reading("single_article_share", 0.95, 0.24, 4, false,
                0.95, 0.95, 0.95, 0.95);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("MORE_DATA_NEEDED");
    }

    @Test
    void anIncompleteBaselineIsNotWorkingNormally() {
        DriftDetector.Reading reading = reading("single_article_share", 0.28, 0.24, 120, true,
                0.26, 0.27, 0.28, 0.29);

        assertThat(DriftDetector.status(reading, settings(), false)).isEqualTo("MORE_DATA_NEEDED");
    }

    @Test
    void processingFailuresStillAlertWithoutABaseline() {
        DriftDetector.Reading reading = reading("processing_failures", 0.02, null, 120, true, 0.02, 0.02, 0.02, 0.02);

        assertThat(DriftDetector.status(reading, settings(), false)).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void aMissingBaselineAsksForMoreData() {
        DriftDetector.Reading reading = reading("average_story_size", 1.0, null, 120, true, 1.0, 1.0, 1.0, 1.0);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("MORE_DATA_NEEDED");
    }

    @Test
    void aMissingCurrentValueAsksForMoreData() {
        DriftDetector.Reading reading = reading("precision", null, 0.9, 0, false);

        assertThat(DriftDetector.status(reading, settings())).isEqualTo("MORE_DATA_NEEDED");
    }

    @Test
    void everyThresholdReadsTheWayRequirementsSectionTenDescribesIt() {
        MonitoringSettings.Drift drift = settings().getDrift();

        // Single-article stories rise by at least ten percentage points.
        assertThat(DriftDetector.crosses("single_article_share", 0.34, 0.24, null, drift)).isTrue();
        assertThat(DriftDetector.crosses("single_article_share", 0.33, 0.24, null, drift)).isFalse();
        // Average story size falls by at least a quarter.
        assertThat(DriftDetector.crosses("average_story_size", 1.5, 2.0, null, drift)).isTrue();
        assertThat(DriftDetector.crosses("average_story_size", 1.6, 2.0, null, drift)).isFalse();
        // Verified precision falls by three points, recall by five.
        assertThat(DriftDetector.crosses("precision", 0.87, 0.90, null, drift)).isTrue();
        assertThat(DriftDetector.crosses("precision", 0.88, 0.90, null, drift)).isFalse();
        assertThat(DriftDetector.crosses("recall", 0.85, 0.90, null, drift)).isTrue();
        assertThat(DriftDetector.crosses("recall", 0.86, 0.90, null, drift)).isFalse();
        // Stories I corrected at least doubles, and only once enough stories were reviewed.
        assertThat(DriftDetector.crosses("stories_corrected", 0.20, 0.10, 25L, drift)).isTrue();
        assertThat(DriftDetector.crosses("stories_corrected", 0.20, 0.10, 5L, drift)).isFalse();
        // Processing failures pass one percent. This one needs no baseline.
        assertThat(DriftDetector.crosses("processing_failures", 0.02, null, null, drift)).isTrue();
        assertThat(DriftDetector.crosses("processing_failures", 0.005, null, null, drift)).isFalse();
    }

    @Test
    void aGroupingChangeIsNeverReportedAsAnAccuracyChange() {
        // Only the three accuracy codes answer to the accuracy thresholds, and they read human answers.
        MonitoringSettings.Drift drift = settings().getDrift();

        assertThat(DriftDetector.crosses("similarity_within", 0.4, 0.9, null, drift)).isFalse();
        assertThat(DriftDetector.crosses("single_article_share", 0.9, 0.1, null, drift)).isTrue();
        assertThat(MetricCatalog.metric("single_article_share").category()).isEqualTo("GROUPING");
        assertThat(MetricCatalog.metric("precision").category()).isEqualTo("ACCURACY");
        assertThat(MetricCatalog.metric("recall").category()).isEqualTo("ACCURACY");
        assertThat(MetricCatalog.metric("similarity_within").category()).isEqualTo("GROUPING");
    }

    @Test
    void accuracyIsNeverInferredFromASimilarityScore() {
        // No similarity measurement is watched for drift, and none sits in the accuracy group.
        List<String> watched = DriftDetector.WATCHED;

        assertThat(watched).doesNotContain("similarity_within", "similarity_between", "borderline_share");
        for (MetricCatalog.Metric metric : MetricCatalog.ACCURACY) {
            assertThat(metric.category()).isEqualTo("ACCURACY");
        }
    }

    @Test
    void theNewsSourceMixDistanceIsZeroForTheSameMixAndOneForNoOverlap() {
        assertThat(DriftDetector.totalVariation(
                java.util.Map.of("a", 3L, "b", 1L), java.util.Map.of("a", 6L, "b", 2L)))
                .isEqualTo(0.0);
        assertThat(DriftDetector.totalVariation(
                java.util.Map.of("a", 5L), java.util.Map.of("b", 5L)))
                .isEqualTo(1.0);
        assertThat(DriftDetector.totalVariation(java.util.Map.of(), java.util.Map.of("b", 5L))).isNull();
    }

    @Test
    void bucketsAreWholeUtcHoursAndDays() {
        Instant at = Instant.parse("2026-12-17T22:51:17Z");

        assertThat(MonitoringStore.floor(at, MonitoringStore.HOUR)).isEqualTo(Instant.parse("2026-12-17T22:00:00Z"));
        assertThat(MonitoringStore.floor(at, MonitoringStore.DAY)).isEqualTo(Instant.parse("2026-12-17T00:00:00Z"));
        assertThat(MonitoringStore.buckets(
                Instant.parse("2026-12-15T00:00:00Z"), Instant.parse("2026-12-18T00:00:00Z"),
                MonitoringStore.DAY)).hasSize(3);
    }
}
