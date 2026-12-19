package com.newsrater.management;

import java.util.ArrayList;
import java.util.List;

/**
 * Status and percentile rules for System health. A missing sample stays null. Percentiles are read
 * from the pooled measurements, never by averaging other percentiles.
 */
final class HealthRules {

    static final int MIN_RATIO_SAMPLE = 20;

    static final int MIN_PERCENTILE_SAMPLE = 20;

    private HealthRules() {
    }

    /** Null when either count was not recorded, or when nothing was attempted. Zero attempts are not a zero rate. */
    static Double errorRate(Long completed, Long failed) {
        if (completed == null || failed == null) {
            return null;
        }
        long attempts = completed + failed;
        if (attempts <= 0) {
            return null;
        }
        return Rates.ratio(failed, attempts);
    }

    /**
     * A high failure share needs {@link #MIN_RATIO_SAMPLE} attempts before it is a failure. Fewer
     * failures are delayed, so one transient error does not fail the step. A paused step stays paused.
     */
    static String ratioStatus(String scheduleStatus, long successes, long failures) {
        if ("PAUSED".equals(scheduleStatus)) {
            return scheduleStatus;
        }
        long seen = successes + failures;
        if (seen <= 0 || failures / (double) seen <= 0.01) {
            return scheduleStatus;
        }
        return seen >= MIN_RATIO_SAMPLE ? "FAILED" : "DELAYED";
    }

    /**
     * Operational only when every required check completed and none are failed, delayed, or paused.
     * A failed database, or two failed critical steps, is a major outage.
     */
    static String overall(List<Signal> signals, boolean checksFresh) {
        if (signals == null || signals.isEmpty()) {
            return "UNKNOWN";
        }
        int failedCritical = 0;
        int failedOther = 0;
        int delayed = 0;
        int pausedCritical = 0;
        boolean sawDatabase = false;
        boolean databaseFailed = false;
        for (Signal signal : signals) {
            if (signal.status() == null) {
                return "UNKNOWN";
            }
            if ("DATABASE".equals(signal.code())) {
                sawDatabase = true;
                databaseFailed = "FAILED".equals(signal.status());
            }
            switch (signal.status()) {
                case "FAILED" -> {
                    if (signal.critical()) {
                        failedCritical++;
                    } else {
                        failedOther++;
                    }
                }
                case "DELAYED" -> delayed++;
                case "PAUSED" -> {
                    if (signal.critical()) {
                        pausedCritical++;
                    }
                }
                case "WORKING", "RUNNING", "WAITING_FOR_DATA" -> {
                    // Checked, and not in trouble. Waiting for work is not an outage.
                }
                default -> {
                    return "UNKNOWN";
                }
            }
        }
        if (!sawDatabase) {
            return "UNKNOWN";
        }
        if (databaseFailed || failedCritical >= 2) {
            return "MAJOR_OUTAGE";
        }
        if (!checksFresh) {
            return "UNKNOWN";
        }
        if (failedCritical == 1) {
            return "PARTIAL_OUTAGE";
        }
        if (delayed > 0 || pausedCritical > 0 || failedOther > 0) {
            return "DEGRADED";
        }
        return "OPERATIONAL";
    }

    /** Null percentiles when fewer than {@link #MIN_PERCENTILE_SAMPLE} measurements were supplied. */
    static Percentiles percentiles(List<Long> samples) {
        List<Long> finite = new ArrayList<>();
        if (samples != null) {
            for (Long sample : samples) {
                if (sample != null && sample >= 0) {
                    finite.add(sample);
                }
            }
        }
        if (finite.size() < MIN_PERCENTILE_SAMPLE) {
            return Percentiles.none(finite.size());
        }
        finite.sort(Long::compareTo);
        return new Percentiles(at(finite, 0.50), at(finite, 0.95), at(finite, 0.99), finite.size());
    }

    /** Linear interpolation on one sorted list. */
    private static double at(List<Long> sorted, double percentile) {
        double rank = percentile * (sorted.size() - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) {
            return sorted.get(low);
        }
        double weight = rank - low;
        return sorted.get(low) * (1 - weight) + sorted.get(high) * weight;
    }

    record Signal(String code, String status, boolean critical) {
    }

    record Percentiles(Double p50, Double p95, Double p99, int sample) {
        static Percentiles none(int sample) {
            return new Percentiles(null, null, null, sample);
        }
    }
}
