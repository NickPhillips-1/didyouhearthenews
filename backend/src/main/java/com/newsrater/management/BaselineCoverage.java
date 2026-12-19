package com.newsrater.management;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Decides whether a requested baseline was actually measured. A 28-day request with only a few days
 * of stored points is incomplete, and an incomplete baseline is never a reason to call the algorithm
 * stable. This class does not read the database and does not change grouping.
 */
final class BaselineCoverage {

    static final String ROLLING = "ROLLING";
    static final String PREVIOUS = "PREVIOUS";
    static final String VERSION = "VERSION";
    static final String BENCHMARK = "BENCHMARK";

    static final String ONE = "ONE";
    static final String MIXED = "MIXED";
    static final String NONE = "NONE";

    private BaselineCoverage() {
    }

    /** One algorithm version's time on the clock. {@code to} is when the next version started. */
    record Span(String versionId, Instant from, Instant to) {
    }

    /**
     * @param method ROLLING, PREVIOUS, VERSION, or BENCHMARK
     * @param observations distinct measured days in the requested window, or frozen pairs for a benchmark
     */
    record Result(
            String method,
            String methodology,
            Instant requestedFrom,
            Instant requestedTo,
            Instant measuredFrom,
            Instant measuredTo,
            long requestedDays,
            long measuredDays,
            long observations,
            boolean complete,
            String versionScope,
            String versionId) {
    }

    static Result cover(
            String method,
            Instant requestedFrom,
            Instant requestedTo,
            Instant historyStart,
            long observations,
            String versionScope,
            String versionId) {
        String code = method == null ? ROLLING : method;
        String scope = versionScope == null ? NONE : versionScope;
        if (BENCHMARK.equals(code)) {
            return new Result(BENCHMARK, "FROZEN_BENCHMARK", null, null, null, null, 0, 0,
                    Math.max(0, observations), false, NONE, null);
        }
        long requestedDays = days(requestedFrom, requestedTo);
        if (historyStart == null || requestedFrom == null || requestedTo == null || !historyStart.isBefore(requestedTo)) {
            return new Result(code, methodology(code), requestedFrom, requestedTo, null, null, requestedDays, 0,
                    Math.max(0, observations), false, scope, versionId);
        }
        Instant measuredFrom = historyStart.isAfter(requestedFrom) ? historyStart : requestedFrom;
        long measuredDays = days(measuredFrom, requestedTo);
        boolean spansRequest = !historyStart.isAfter(requestedFrom);
        boolean complete = spansRequest && requestedDays > 0 && measuredDays >= requestedDays && observations > 0;
        return new Result(code, methodology(code), requestedFrom, requestedTo, measuredFrom, requestedTo,
                requestedDays, measuredDays, Math.max(0, observations), complete, scope, versionId);
    }

    /** The version that covers the whole window, MIXED when more than one does, NONE when none does. */
    static Result versionOf(List<Span> spans, Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to) || spans == null || spans.isEmpty()) {
            return new Result(ROLLING, methodology(ROLLING), from, to, null, null, days(from, to), 0, 0, false, NONE, null);
        }
        String found = null;
        boolean mixed = false;
        for (Span span : spans) {
            if (span == null || span.from() == null || span.to() == null || span.versionId() == null
                    || !span.from().isBefore(span.to())) {
                continue;
            }
            boolean overlaps = span.from().isBefore(to) && span.to().isAfter(from);
            if (!overlaps) {
                continue;
            }
            boolean covers = !span.from().isAfter(from) && !span.to().isBefore(to);
            if (!covers || (found != null && !found.equals(span.versionId()))) {
                mixed = true;
                break;
            }
            found = span.versionId();
        }
        if (mixed || found == null) {
            return new Result(ROLLING, methodology(ROLLING), from, to, null, null, days(from, to), 0, 0, false,
                    mixed ? MIXED : NONE, null);
        }
        return new Result(ROLLING, methodology(ROLLING), from, to, null, null, days(from, to), 0, 0, false, ONE, found);
    }

    static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return ROLLING;
        }
        return switch (raw.trim().toUpperCase()) {
            case PREVIOUS -> PREVIOUS;
            case VERSION -> VERSION;
            case BENCHMARK -> BENCHMARK;
            case ROLLING -> ROLLING;
            default -> null;
        };
    }

    private static String methodology(String method) {
        return switch (method) {
            case PREVIOUS -> "PREVIOUS_PERIOD";
            case VERSION -> "VERSION_WINDOW";
            case BENCHMARK -> "FROZEN_BENCHMARK";
            default -> "ROLLING_WINDOW";
        };
    }

    private static long days(Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            return 0;
        }
        return Duration.between(from, to).toDays();
    }
}
