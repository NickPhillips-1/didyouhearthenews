package com.newsrater.management;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Bucket edges for the activity volume chart. Empty history produces no points. */
final class ActivityVolume {

    private ActivityVolume() {
    }

    record Spec(Instant from, Instant to, Instant previousFrom, long stepMillis, int buckets, String bucket) {

        Instant start(int index) {
            return from.plusMillis(stepMillis * index);
        }

        int indexOf(Instant at) {
            if (at == null || at.isBefore(from) || !at.isBefore(to)) {
                return -1;
            }
            long index = Duration.between(from, at).toMillis() / stepMillis;
            if (index < 0 || index >= buckets) {
                return -1;
            }
            return (int) index;
        }
    }

    static Spec spec(String range, Instant now, Instant earliest) {
        Instant end = now == null ? Instant.now() : now;
        String code = range == null || range.isBlank() ? "7d" : range;
        return switch (code) {
            case "1h" -> fixed(end, Duration.ofHours(1), Duration.ofMinutes(5), "FIVE_MINUTES");
            case "24h" -> fixed(end, Duration.ofHours(24), Duration.ofHours(1), "HOUR");
            case "30d" -> fixed(end, Duration.ofDays(30), Duration.ofDays(1), "DAY");
            case "all" -> all(end, earliest);
            default -> fixed(end, Duration.ofDays(7), Duration.ofDays(1), "DAY");
        };
    }

    private static Spec fixed(Instant end, Duration span, Duration step, String bucket) {
        Instant from = end.minus(span);
        int buckets = (int) (span.toMillis() / step.toMillis());
        return new Spec(from, end, from.minus(span), step.toMillis(), buckets, bucket);
    }

    private static Spec all(Instant end, Instant earliest) {
        if (earliest == null || !earliest.isBefore(end)) {
            return new Spec(end, end, null, Duration.ofDays(1).toMillis(), 0, "DAY");
        }
        Instant from = earliest.truncatedTo(ChronoUnit.DAYS);
        long days = Math.max(1, Duration.between(from, end).toDays() + 1);
        long stepDays = Math.max(1, (days + 29) / 30);
        int buckets = (int) ((days + stepDays - 1) / stepDays);
        long step = Duration.ofDays(stepDays).toMillis();
        Instant to = from.plusMillis(step * buckets);
        if (to.isBefore(end)) {
            to = end;
        }
        return new Spec(from, to, null, step, buckets, stepDays == 1 ? "DAY" : "WEEK");
    }
}
