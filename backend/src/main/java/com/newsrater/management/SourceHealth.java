package com.newsrater.management;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Collection health for one news source. A successful collection that found no new article is healthy.
 * A missed schedule is delayed. Consecutive failures are failing. An intentional pause is paused.
 * Approval and political rating are not health.
 */
public final class SourceHealth {

    public static final String HEALTHY = "HEALTHY";
    public static final String DELAYED = "DELAYED";
    public static final String FAILING = "FAILING";
    public static final String PAUSED = "PAUSED";
    public static final String NOT_CONFIGURED = "NOT_CONFIGURED";
    public static final String NOT_ENOUGH_DATA = "NOT_ENOUGH_DATA";

    public static final int DEFAULT_FAILURE_STREAK = 2;
    public static final int DEFAULT_DELAY_INTERVALS = 3;

    private SourceHealth() {
    }

    /**
     * One configured feed. {@code interval} is that feed's schedule, or the platform poll when unset.
     * {@code consecutiveFailures} counts finished failures from the newest run backward.
     */
    public record Signal(
            boolean hasEndpoint,
            boolean approved,
            boolean enabled,
            boolean pausedByAdmin,
            String lastStatus,
            int consecutiveFailures,
            Instant lastSuccess,
            Duration interval) {
    }

    public static String assess(boolean ingestOn, List<Signal> feeds, Instant now, int failureStreak, int delayIntervals) {
        if (feeds == null || feeds.isEmpty() || feeds.stream().noneMatch(Signal::hasEndpoint)) {
            return NOT_CONFIGURED;
        }
        if (!ingestOn) {
            return PAUSED;
        }
        List<Signal> live = feeds.stream()
                .filter(feed -> feed.hasEndpoint() && feed.approved() && feed.enabled() && !feed.pausedByAdmin())
                .toList();
        if (live.isEmpty()) {
            boolean approved = feeds.stream().anyMatch(Signal::approved);
            boolean paused = feeds.stream().anyMatch(Signal::pausedByAdmin)
                    || (approved && feeds.stream().noneMatch(Signal::enabled));
            return paused ? PAUSED : NOT_ENOUGH_DATA;
        }
        int need = Math.max(2, failureStreak);
        int streak = live.stream().mapToInt(Signal::consecutiveFailures).max().orElse(0);
        if (streak >= need) {
            return FAILING;
        }
        if (live.stream().noneMatch(feed -> feed.lastStatus() != null)) {
            return NOT_ENOUGH_DATA;
        }
        int gaps = Math.max(1, delayIntervals);
        for (Signal feed : live) {
            if (feed.lastStatus() == null) {
                continue;
            }
            Duration interval = feed.interval() == null || feed.interval().isZero() || feed.interval().isNegative()
                    ? Duration.ofMinutes(1) : feed.interval();
            Instant deadline = now.minus(interval.multipliedBy(gaps));
            if (feed.lastSuccess() == null || feed.lastSuccess().isBefore(deadline)) {
                return DELAYED;
            }
        }
        return HEALTHY;
    }
}
