package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SourceHealthTest {

    private static final Instant NOW = Instant.parse("2026-12-18T16:00:00Z");
    private static final Duration HOUR = Duration.ofHours(1);

    @Test
    void aSuccessfulCollectionWithNoNewArticleStaysHealthy() {
        SourceHealth.Signal feed = live("SUCCEEDED", 0, NOW.minus(Duration.ofMinutes(20)));
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.HEALTHY);
    }

    @Test
    void twoFailuresInARowAreFailingEvenWhenAnOlderSuccessIsRecent() {
        SourceHealth.Signal feed = new SourceHealth.Signal(
                true, true, true, false, "FAILED", 2, NOW.minus(Duration.ofMinutes(30)), HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.FAILING);
    }

    @Test
    void oneFailureWithARecentSuccessIsNotFailing() {
        SourceHealth.Signal feed = new SourceHealth.Signal(
                true, true, true, false, "FAILED", 1, NOW.minus(Duration.ofMinutes(30)), HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.HEALTHY);
    }

    @Test
    void aMissedScheduleIsDelayedRatherThanUnhealthyForSilence() {
        SourceHealth.Signal feed = live("SUCCEEDED", 0, NOW.minus(Duration.ofHours(5)));
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.DELAYED);
    }

    @Test
    void anApprovedFeedThatIsSwitchedOffIsPaused() {
        SourceHealth.Signal feed = new SourceHealth.Signal(true, true, false, true, "SUCCEEDED", 0, NOW, HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.PAUSED);
    }

    @Test
    void thePlatformPauseOverridesAHealthyFeed() {
        assertThat(SourceHealth.assess(false, List.of(live("SUCCEEDED", 0, NOW)), NOW, 2, 3))
                .isEqualTo(SourceHealth.PAUSED);
    }

    @Test
    void aFeedWithNoEndpointIsNotConfigured() {
        SourceHealth.Signal feed = new SourceHealth.Signal(false, false, false, false, null, 0, null, HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.NOT_CONFIGURED);
    }

    @Test
    void aCollectingFeedThatHasNeverFinishedIsNotEnoughData() {
        SourceHealth.Signal feed = new SourceHealth.Signal(true, true, true, false, null, 0, null, HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.NOT_ENOUGH_DATA);
    }

    @Test
    void aConfiguredSourceWaitingForApprovalIsNotFailing() {
        SourceHealth.Signal feed = new SourceHealth.Signal(true, false, false, false, null, 0, null, HOUR);
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.NOT_ENOUGH_DATA);
    }

    @Test
    void aShorterScheduleUsesItsOwnInterval() {
        SourceHealth.Signal feed = live("SUCCEEDED", 0, NOW.minus(Duration.ofMinutes(20)));
        SourceHealth.Signal tight = new SourceHealth.Signal(
                true, true, true, false, "SUCCEEDED", 0, NOW.minus(Duration.ofMinutes(20)), Duration.ofMinutes(5));
        assertThat(SourceHealth.assess(true, List.of(feed), NOW, 2, 3)).isEqualTo(SourceHealth.HEALTHY);
        assertThat(SourceHealth.assess(true, List.of(tight), NOW, 2, 3)).isEqualTo(SourceHealth.DELAYED);
    }

    private static SourceHealth.Signal live(String status, int failures, Instant success) {
        return new SourceHealth.Signal(true, true, true, false, status, failures, success, HOUR);
    }
}
