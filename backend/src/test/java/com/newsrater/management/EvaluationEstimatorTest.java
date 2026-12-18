package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.newsrater.dto.ManagementEstimateDto;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verified accuracy from administrator answers. Every value ships with the numerator, the denominator,
 * and the sample it came from, and is null until the minimum number of answers per stratum is reached.
 * Targeted pairs never enter these numbers, and nothing here is derived from a similarity score.
 */
class EvaluationEstimatorTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 17);
    private static final int MINIMUM = 30;

    private static List<EvaluationEstimator.Answer> answers(
            String stratum, long population, int same, int different) {
        List<EvaluationEstimator.Answer> answers = new ArrayList<>();
        for (int i = 0; i < same; i++) {
            answers.add(new EvaluationEstimator.Answer(DAY, stratum, population, true));
        }
        for (int i = 0; i < different; i++) {
            answers.add(new EvaluationEstimator.Answer(DAY, stratum, population, false));
        }
        return answers;
    }

    @Test
    void precisionRecallAndF1MatchTheirHandComputedValues() {
        // 40 of 100 pairs grouped together were reviewed, 36 belong together: 90 of the 100 do.
        // 40 of 200 pairs kept apart were reviewed, 10 belong together: 50 of the 200 do.
        List<EvaluationEstimator.Answer> all = new ArrayList<>();
        all.addAll(answers(EvaluationEstimator.GROUPED, 100, 36, 4));
        all.addAll(answers(EvaluationEstimator.SEPARATED, 200, 10, 30));

        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(all, MINIMUM);

        assertThat(estimates.precision().value()).isCloseTo(0.9, within(1e-9));
        assertThat(estimates.precision().numerator()).isEqualTo(36);
        assertThat(estimates.precision().denominator()).isEqualTo(40);
        assertThat(estimates.recall().value()).isCloseTo(90.0 / 140.0, within(1e-9));
        assertThat(estimates.f1().value())
                .isCloseTo(2 * 0.9 * (90.0 / 140.0) / (0.9 + 90.0 / 140.0), within(1e-9));
        assertThat(estimates.incorrectMerges().value()).isCloseTo(0.1, within(1e-9));
        assertThat(estimates.incorrectMerges().numerator()).isEqualTo(4);
        assertThat(estimates.incorrectSplits().value()).isCloseTo(0.25, within(1e-9));
        assertThat(estimates.incorrectSplits().numerator()).isEqualTo(10);
    }

    @Test
    void everyValueCarriesItsSampleAndAWilsonInterval() {
        List<EvaluationEstimator.Answer> all = new ArrayList<>();
        all.addAll(answers(EvaluationEstimator.GROUPED, 100, 36, 4));
        all.addAll(answers(EvaluationEstimator.SEPARATED, 200, 10, 30));

        ManagementEstimateDto precision = EvaluationEstimator.estimate(all, MINIMUM).precision();

        assertThat(precision.minimum()).isEqualTo(MINIMUM);
        assertThat(precision.enoughData()).isTrue();
        assertThat(precision.low()).isNotNull().isLessThan(precision.value());
        assertThat(precision.high()).isNotNull().isGreaterThan(precision.value());
    }

    @Test
    void belowTheMinimumEveryValueIsNullAndTheCountIsStillReported() {
        List<EvaluationEstimator.Answer> all = answers(EvaluationEstimator.GROUPED, 100, 9, 1);

        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(all, MINIMUM);

        assertThat(estimates.precision().value()).isNull();
        assertThat(estimates.precision().enoughData()).isFalse();
        assertThat(estimates.precision().denominator()).isEqualTo(10);
        assertThat(estimates.recall().value()).isNull();
        assertThat(estimates.f1().value()).isNull();
        assertThat(estimates.incorrectMerges().value()).isNull();
        assertThat(estimates.incorrectSplits().value()).isNull();
    }

    @Test
    void recallWaitsForAnswersOnBothSides() {
        // Plenty of grouped answers, none on pairs kept apart: precision is ready, recall is not.
        List<EvaluationEstimator.Answer> all = answers(EvaluationEstimator.GROUPED, 100, 36, 4);

        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(all, MINIMUM);

        assertThat(estimates.precision().enoughData()).isTrue();
        assertThat(estimates.recall().value()).isNull();
        assertThat(estimates.f1().value()).isNull();
        assertThat(estimates.incorrectSplits().value()).isNull();
    }

    @Test
    void noAnswersAtAllGiveNoNumbersAndNoFailure() {
        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(List.of(), MINIMUM);

        assertThat(estimates.precision().value()).isNull();
        assertThat(estimates.precision().numerator()).isZero();
        assertThat(estimates.precision().denominator()).isZero();
        assertThat(estimates.precision().low()).isNull();
        assertThat(estimates.recall().value()).isNull();
    }

    @Test
    void aTargetedStratumNeverMovesTheseNumbers() {
        List<EvaluationEstimator.Answer> representative = new ArrayList<>();
        representative.addAll(answers(EvaluationEstimator.GROUPED, 100, 36, 4));
        representative.addAll(answers(EvaluationEstimator.SEPARATED, 200, 10, 30));
        List<EvaluationEstimator.Answer> withTargeted = new ArrayList<>(representative);
        withTargeted.addAll(answers(EvaluationSampler.BORDERLINE, 50, 0, 40));
        withTargeted.addAll(answers(EvaluationSampler.LOW_CONFIDENCE, 50, 0, 40));
        withTargeted.addAll(answers(EvaluationSampler.POSSIBLE_MISSED_MATCH, 50, 40, 0));

        EvaluationEstimator.Estimates clean = EvaluationEstimator.estimate(representative, MINIMUM);
        EvaluationEstimator.Estimates mixed = EvaluationEstimator.estimate(withTargeted, MINIMUM);

        assertThat(mixed.precision().value()).isEqualTo(clean.precision().value());
        assertThat(mixed.recall().value()).isEqualTo(clean.recall().value());
        assertThat(mixed.precision().denominator()).isEqualTo(clean.precision().denominator());
    }

    @Test
    void aDayWeighsItsAnswersByThePopulationTheyWereDrawnFrom() {
        // Two days, the same answers, very different populations: the busy day carries more.
        List<EvaluationEstimator.Answer> all = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            all.add(new EvaluationEstimator.Answer(DAY, EvaluationEstimator.GROUPED, 300, i < 15));
        }
        for (int i = 0; i < 30; i++) {
            all.add(new EvaluationEstimator.Answer(DAY.plusDays(1), EvaluationEstimator.GROUPED, 30, true));
        }

        EvaluationEstimator.Estimates estimates = EvaluationEstimator.estimate(all, MINIMUM);

        // Day one contributes 150 of 300, day two 30 of 30: 180 of 330.
        assertThat(estimates.precision().value()).isCloseTo(180.0 / 330.0, within(1e-9));
        assertThat(estimates.precision().denominator()).isEqualTo(60);
    }

    @Test
    void aFixedSetScoresWithoutDayWeighting() {
        ManagementEstimateDto plain = EvaluationEstimator.plain(45, 50, MINIMUM);

        assertThat(plain.value()).isCloseTo(0.9, within(1e-9));
        assertThat(plain.enoughData()).isTrue();
        assertThat(EvaluationEstimator.plain(5, 6, MINIMUM).value()).isNull();
        assertThat(EvaluationEstimator.plain(0, 0, MINIMUM).value()).isNull();
    }

    @Test
    void thePairsPerDayAreSplitTwoThirdsRepresentative() {
        var fifteen = EvaluationSampler.allocate(15);

        assertThat(fifteen.get(EvaluationSampler.RANDOM_GROUPED)
                + fifteen.get(EvaluationSampler.RANDOM_SEPARATED)).isEqualTo(10);
        assertThat(fifteen.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(15);
        assertThat(EvaluationSampler.allocate(10).values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(10);
        assertThat(EvaluationSampler.allocate(20).values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(20);
        // The two random strata split the representative share as evenly as a whole number allows.
        var twenty = EvaluationSampler.allocate(20);
        assertThat(twenty.get(EvaluationSampler.RANDOM_GROUPED)
                - twenty.get(EvaluationSampler.RANDOM_SEPARATED)).isBetween(0, 1);
    }
}
