package com.newsrater.management;

import com.newsrater.dto.ManagementEstimateDto;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Verified accuracy from answered representative pairs. Each sampling day weighs its answers by the
 * population it was drawn from: for stratum s, T_s = sum over days of N * same / answered.
 * Precision = T_grouped / N_grouped. Recall = T_grouped / (T_grouped + T_separated). Below the
 * minimum number of answered pairs every value is null. "I'm not sure" never reaches this class.
 */
final class EvaluationEstimator {

    static final String GROUPED = "RANDOM_GROUPED";
    static final String SEPARATED = "RANDOM_SEPARATED";

    private EvaluationEstimator() {
    }

    /** One answered representative pair. {@code population} is its stratum's size on the day it was drawn. */
    record Answer(LocalDate day, String stratum, long population, boolean same) {
    }

    record Estimates(
            ManagementEstimateDto precision,
            ManagementEstimateDto recall,
            ManagementEstimateDto f1,
            ManagementEstimateDto incorrectMerges,
            ManagementEstimateDto incorrectSplits) {
    }

    static Estimates estimate(List<Answer> answers, int minimum) {
        Stratum grouped = stratum(answers, GROUPED);
        Stratum separated = stratum(answers, SEPARATED);
        boolean precisionReady = grouped.answered >= minimum && grouped.answered > 0;
        boolean recallReady = precisionReady && separated.answered >= minimum && separated.answered > 0;

        Double precision = precisionReady ? Rates.ratio(grouped.total, grouped.population) : null;
        Double recall = recallReady ? Rates.ratio(grouped.total, grouped.total + separated.total) : null;
        Double f1 = precision != null && recall != null && precision + recall > 0
                ? Rates.finite(2 * precision * recall / (precision + recall)) : null;
        Double merges = precision == null ? null : Rates.finite(1 - precision);
        Double splits = recallReady ? Rates.ratio(separated.total, separated.population) : null;

        long sameTogether = grouped.same;
        long sameApart = separated.same;
        return new Estimates(
                estimate(grouped.same, grouped.answered, precision, minimum, precisionReady),
                estimate(sameTogether, sameTogether + sameApart, recall, minimum, recallReady),
                new ManagementEstimateDto(grouped.same + separated.same, grouped.answered + separated.answered,
                        f1, null, null, minimum, recallReady && f1 != null),
                estimate(grouped.answered - grouped.same, grouped.answered, merges, minimum, precisionReady),
                estimate(separated.same, separated.answered, splits, minimum, recallReady));
    }

    /** An unweighted estimate on a fixed set, such as the benchmark. */
    static ManagementEstimateDto plain(long numerator, long denominator, int minimum) {
        boolean ready = denominator >= minimum && denominator > 0;
        return estimate(numerator, denominator, ready ? Rates.ratio(numerator, denominator) : null, minimum, ready);
    }

    static ManagementEstimateDto estimate(long numerator, long denominator, Double value, int minimum, boolean ready) {
        double[] interval = Rates.wilson(numerator, denominator);
        return new ManagementEstimateDto(
                numerator,
                denominator,
                ready ? value : null,
                ready && interval != null ? interval[0] : null,
                ready && interval != null ? interval[1] : null,
                minimum,
                ready && value != null);
    }

    private static Stratum stratum(List<Answer> answers, String name) {
        Map<LocalDate, long[]> days = new HashMap<>();
        for (Answer answer : answers) {
            if (!name.equals(answer.stratum())) {
                continue;
            }
            long[] day = days.computeIfAbsent(answer.day(), ignored -> new long[3]);
            day[0] = Math.max(day[0], answer.population());
            day[1]++;
            if (answer.same()) {
                day[2]++;
            }
        }
        Stratum stratum = new Stratum();
        for (long[] day : days.values()) {
            long population = Math.max(day[0], day[1]);
            stratum.population += population;
            stratum.total += population * (double) day[2] / day[1];
            stratum.answered += day[1];
            stratum.same += day[2];
        }
        return stratum;
    }

    private static final class Stratum {
        double population;
        double total;
        long answered;
        long same;
    }
}
