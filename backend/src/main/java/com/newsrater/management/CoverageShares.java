package com.newsrater.management;

/**
 * Precise political-coverage percents. {@code count / denominator * 100} with no remainder handed to
 * one side. Equal counts stay equal. A zero denominator is null, never NaN. Rounding to one decimal
 * is a display concern and is not done here.
 */
final class CoverageShares {

    /** Counts recorded on {@code cluster.fact_distribution} still use the public whole-percent method. */
    static final String RECORDED_METHOD = "public-remainder-v1";

    /** Percents computed when Management reads coverage. */
    static final String METHOD = "precise-v1";

    /** A story depends on one news source when it has at least this many articles and one source is half or more. */
    static final int CONCENTRATION_ARTICLES = 3;

    static final double CONCENTRATION_SHARE = 0.5;

    private CoverageShares() {
    }

    /** A percent in {@code [0, 100]}, or null when {@code denominator} is not positive. */
    static Double percent(int count, int denominator) {
        if (denominator <= 0 || count < 0) {
            return null;
        }
        double value = count * 100.0 / denominator;
        return Double.isFinite(value) ? value : null;
    }

    /** A ratio in {@code [0, 1]}, or null when {@code denominator} is not positive. */
    static Double ratio(int count, int denominator) {
        if (denominator <= 0 || count < 0) {
            return null;
        }
        double value = (double) count / denominator;
        return Double.isFinite(value) ? value : null;
    }

    /** Percentage-point change. Null when either reading is missing. */
    static Double points(Double current, Double previous) {
        if (current == null || previous == null) {
            return null;
        }
        double value = current - previous;
        return Double.isFinite(value) ? value : null;
    }
}
