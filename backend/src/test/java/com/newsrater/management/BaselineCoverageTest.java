package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A requested baseline is complete only when measurements exist for that whole span. A short history
 * is reported as the days it actually covers and is never marked complete.
 */
class BaselineCoverageTest {

    private static final Instant DAY = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void aPartialHistoryIsNotAFullBaseline() {
        Instant requestedFrom = DAY;
        Instant requestedTo = DAY.plusSeconds(28L * 86_400);
        Instant history = DAY.plusSeconds(18L * 86_400);

        BaselineCoverage.Result result = BaselineCoverage.cover(
                BaselineCoverage.ROLLING, requestedFrom, requestedTo, history, 10, BaselineCoverage.ONE, "v1");

        assertThat(result.complete()).isFalse();
        assertThat(result.requestedDays()).isEqualTo(28);
        assertThat(result.measuredDays()).isEqualTo(10);
        assertThat(result.measuredFrom()).isEqualTo(history);
        assertThat(result.observations()).isEqualTo(10);
        assertThat(result.versionId()).isEqualTo("v1");
    }

    @Test
    void aHistoryThatCoversTheRequestCanBeComplete() {
        Instant requestedFrom = DAY.plusSeconds(10L * 86_400);
        Instant requestedTo = requestedFrom.plusSeconds(28L * 86_400);
        Instant history = DAY;

        BaselineCoverage.Result result = BaselineCoverage.cover(
                BaselineCoverage.ROLLING, requestedFrom, requestedTo, history, 28, BaselineCoverage.ONE, "v1");

        assertThat(result.complete()).isTrue();
        assertThat(result.requestedDays()).isEqualTo(28);
        assertThat(result.measuredDays()).isEqualTo(28);
        assertThat(result.measuredFrom()).isEqualTo(requestedFrom);
    }

    @Test
    void noStoredPointsMeansTheBaselineIsIncompleteEvenWhenTheClockCoversIt() {
        Instant requestedFrom = DAY;
        Instant requestedTo = DAY.plusSeconds(7L * 86_400);

        BaselineCoverage.Result result = BaselineCoverage.cover(
                BaselineCoverage.PREVIOUS, requestedFrom, requestedTo, DAY, 0, BaselineCoverage.NONE, null);

        assertThat(result.complete()).isFalse();
        assertThat(result.observations()).isZero();
    }

    @Test
    void anEmptyDatabaseHasNoMeasuredBaseline() {
        BaselineCoverage.Result result = BaselineCoverage.cover(
                BaselineCoverage.ROLLING, DAY, DAY.plusSeconds(28L * 86_400), null, 0, BaselineCoverage.NONE, null);

        assertThat(result.complete()).isFalse();
        assertThat(result.measuredFrom()).isNull();
        assertThat(result.measuredDays()).isZero();
        assertThat(result.requestedDays()).isEqualTo(28);
    }

    @Test
    void theFixedTestSetIsNotATimeBaseline() {
        BaselineCoverage.Result result = BaselineCoverage.cover(
                BaselineCoverage.BENCHMARK, DAY, DAY.plusSeconds(28L * 86_400), DAY, 40, BaselineCoverage.ONE, "v1");

        assertThat(result.complete()).isFalse();
        assertThat(result.method()).isEqualTo(BaselineCoverage.BENCHMARK);
        assertThat(result.methodology()).isEqualTo("FROZEN_BENCHMARK");
        assertThat(result.observations()).isEqualTo(40);
        assertThat(result.requestedFrom()).isNull();
    }

    @Test
    void moreThanOneVersionInTheWindowIsMixed() {
        Instant from = DAY;
        Instant to = DAY.plusSeconds(10L * 86_400);
        BaselineCoverage.Result note = BaselineCoverage.versionOf(List.of(
                new BaselineCoverage.Span("v1", DAY.minusSeconds(86_400), DAY.plusSeconds(4L * 86_400)),
                new BaselineCoverage.Span("v2", DAY.plusSeconds(4L * 86_400), to.plusSeconds(86_400))),
                from, to);

        assertThat(note.versionScope()).isEqualTo(BaselineCoverage.MIXED);
        assertThat(note.versionId()).isNull();
    }

    @Test
    void oneVersionThatCoversTheWindowIsNamed() {
        Instant from = DAY.plusSeconds(2L * 86_400);
        Instant to = DAY.plusSeconds(8L * 86_400);
        BaselineCoverage.Result note = BaselineCoverage.versionOf(List.of(
                new BaselineCoverage.Span("v1", DAY, DAY.plusSeconds(20L * 86_400))),
                from, to);

        assertThat(note.versionScope()).isEqualTo(BaselineCoverage.ONE);
        assertThat(note.versionId()).isEqualTo("v1");
    }

    @Test
    void unknownBaselineNamesAreRejected() {
        assertThat(BaselineCoverage.normalize("previous")).isEqualTo(BaselineCoverage.PREVIOUS);
        assertThat(BaselineCoverage.normalize(" ")).isEqualTo(BaselineCoverage.ROLLING);
        assertThat(BaselineCoverage.normalize("forever")).isNull();
    }
}
