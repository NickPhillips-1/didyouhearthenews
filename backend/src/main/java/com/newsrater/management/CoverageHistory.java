package com.newsrater.management;

import com.newsrater.dto.ManagementCoverageDeltaDto;
import com.newsrater.dto.ManagementCoverageHistoryPointDto;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a coverage series from stored per-story snapshots. A later rating change does not alter a
 * snapshot. Missing stories are left out, not drawn as zero. By story, each story's own article
 * distribution is averaged. By article, the snapshot counts are added first.
 */
final class CoverageHistory {

    private CoverageHistory() {
    }

    /** One stored story snapshot. Counts are the leans recorded at {@code at}. */
    record Shot(
            long subject,
            Instant at,
            int left,
            int leanLeft,
            int center,
            int leanRight,
            int right,
            int untracked) {

        int[] five() {
            return new int[] {left, leanLeft, center, leanRight, right};
        }

        int rated() {
            return left + leanLeft + center + leanRight + right;
        }
    }

    /** One rated article at a publication time. index is 0–4 for LEFT through RIGHT. */
    record ArticleLean(Instant at, int index) {
    }

    /**
     * Running share of rated articles as of each bucket. Articles are sorted by time. {@code undated}
     * counts are added on the last bucket. Points are marked backfilled: the rating is today's.
     */
    static List<ManagementCoverageHistoryPointDto> running(
            List<ArticleLean> articles, int[] undated, List<Instant> bucketEnds) {
        int[] five = new int[5];
        int cursor = 0;
        List<ManagementCoverageHistoryPointDto> points = new ArrayList<>();
        for (int bucket = 0; bucket < bucketEnds.size(); bucket++) {
            Instant end = bucketEnds.get(bucket);
            while (cursor < articles.size() && !articles.get(cursor).at().isAfter(end)) {
                five[articles.get(cursor).index()]++;
                cursor++;
            }
            int[] counts = five.clone();
            if (bucket == bucketEnds.size() - 1 && undated != null) {
                for (int i = 0; i < 5; i++) {
                    counts[i] += undated[i];
                }
            }
            points.add(ratedPoint(end, counts, true));
        }
        return points;
    }

    private static ManagementCoverageHistoryPointDto ratedPoint(Instant at, int[] five, boolean backfilled) {
        int rated = five[0] + five[1] + five[2] + five[3] + five[4];
        if (rated <= 0) {
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(at), null, null, null, null, null, null, null, null, null, 0, backfilled);
        }
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(at),
                CoverageShares.percent(five[0], rated),
                CoverageShares.percent(five[1], rated),
                CoverageShares.percent(five[2], rated),
                CoverageShares.percent(five[3], rated),
                CoverageShares.percent(five[4], rated),
                CoverageShares.percent(five[0] + five[1], rated),
                CoverageShares.percent(five[3] + five[4], rated),
                null,
                null,
                rated,
                backfilled);
    }

    static List<ManagementCoverageHistoryPointDto> series(
            List<Shot> baseline,
            List<Shot> events,
            List<Instant> bucketEnds,
            String view,
            String base,
            String metric) {
        Map<Long, Shot> latest = new LinkedHashMap<>();
        for (Shot shot : baseline) {
            if (shot.at() != null) {
                latest.put(shot.subject(), shot);
            }
        }
        List<Shot> ordered = new ArrayList<>(events);
        ordered.sort((left, right) -> {
            if (left.at() == null || right.at() == null) {
                return 0;
            }
            return left.at().compareTo(right.at());
        });
        int cursor = 0;
        List<ManagementCoverageHistoryPointDto> points = new ArrayList<>(bucketEnds.size());
        boolean byStory = "by_story".equals(view);
        boolean all = "all".equals(base);
        for (Instant end : bucketEnds) {
            while (cursor < ordered.size()) {
                Shot shot = ordered.get(cursor);
                if (shot.at() == null || shot.at().isAfter(end)) {
                    break;
                }
                latest.put(shot.subject(), shot);
                cursor++;
            }
            points.add(point(end, latest, byStory, all, metric));
        }
        return points;
    }

    static List<ManagementCoverageDeltaDto> change(List<ManagementCoverageHistoryPointDto> points, String metric) {
        ManagementCoverageHistoryPointDto first = null;
        ManagementCoverageHistoryPointDto last = null;
        for (ManagementCoverageHistoryPointDto point : points) {
            if (point.sample() <= 0) {
                continue;
            }
            if (first == null) {
                first = point;
            }
            last = point;
        }
        if (first == null || last == null || first == last) {
            return List.of();
        }
        if ("completeness".equals(metric)) {
            return List.of(new ManagementCoverageDeltaDto("COMPLETENESS", CoverageShares.points(last.value(), first.value())));
        }
        List<ManagementCoverageDeltaDto> deltas = new ArrayList<>();
        deltas.add(delta("LEFT", last.left(), first.left()));
        deltas.add(delta("LEAN_LEFT", last.leanLeft(), first.leanLeft()));
        deltas.add(delta("CENTER", last.center(), first.center()));
        deltas.add(delta("LEAN_RIGHT", last.leanRight(), first.leanRight()));
        deltas.add(delta("RIGHT", last.right(), first.right()));
        deltas.add(delta("LEFT_GROUP", last.leftGroup(), first.leftGroup()));
        deltas.add(delta("RIGHT_GROUP", last.rightGroup(), first.rightGroup()));
        deltas.add(delta("UNRATED", last.unrated(), first.unrated()));
        return List.copyOf(deltas);
    }

    private static ManagementCoverageDeltaDto delta(String lean, Double current, Double previous) {
        return new ManagementCoverageDeltaDto(lean, CoverageShares.points(current, previous));
    }

    private static ManagementCoverageHistoryPointDto point(
            Instant at, Map<Long, Shot> latest, boolean byStory, boolean all, String metric) {
        if ("completeness".equals(metric)) {
            int rated = 0;
            int untracked = 0;
            for (Shot shot : latest.values()) {
                rated += shot.rated();
                untracked += shot.untracked();
            }
            int sample = rated + untracked;
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(at), null, null, null, null, null, null, null, null,
                    CoverageShares.percent(rated, sample), sample, false);
        }
        if (byStory) {
            return storyPoint(at, latest, all, metric);
        }
        int[] five = new int[5];
        int untracked = 0;
        for (Shot shot : latest.values()) {
            int[] counts = shot.five();
            for (int i = 0; i < 5; i++) {
                five[i] += counts[i];
            }
            untracked += shot.untracked();
        }
        return fromCounts(at, five, untracked, all, metric);
    }

    private static ManagementCoverageHistoryPointDto storyPoint(
            Instant at, Map<Long, Shot> latest, boolean all, String metric) {
        double[] fractions = new double[6];
        int included = 0;
        for (Shot shot : latest.values()) {
            int rated = shot.rated();
            int denominator = all ? rated + shot.untracked() : rated;
            if (denominator <= 0) {
                continue;
            }
            included++;
            int[] five = shot.five();
            for (int i = 0; i < 5; i++) {
                fractions[i] += five[i] / (double) denominator;
            }
            fractions[5] += shot.untracked() / (double) denominator;
        }
        if (included == 0) {
            return empty(at);
        }
        if ("volume".equals(metric)) {
            int[] five = new int[5];
            int untracked = 0;
            for (Shot shot : latest.values()) {
                int[] counts = shot.five();
                for (int i = 0; i < 5; i++) {
                    five[i] += counts[i];
                }
                untracked += shot.untracked();
            }
            return fromCounts(at, five, untracked, all, metric);
        }
        Double left = mean(fractions[0], included);
        Double leanLeft = mean(fractions[1], included);
        Double center = mean(fractions[2], included);
        Double leanRight = mean(fractions[3], included);
        Double right = mean(fractions[4], included);
        Double unrated = all ? mean(fractions[5], included) : null;
        Double leftGroup = mean(fractions[0] + fractions[1], included);
        Double rightGroup = mean(fractions[3] + fractions[4], included);
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(at), left, leanLeft, center, leanRight, right, leftGroup, rightGroup, unrated,
                null, included, false);
    }

    private static ManagementCoverageHistoryPointDto fromCounts(
            Instant at, int[] five, int untracked, boolean all, String metric) {
        int rated = 0;
        for (int count : five) {
            rated += count;
        }
        int denominator = all ? rated + untracked : rated;
        boolean volume = "volume".equals(metric);
        if (!volume && denominator <= 0) {
            return empty(at);
        }
        int sample = volume ? rated + untracked : denominator;
        if (volume) {
            return new ManagementCoverageHistoryPointDto(
                    Rates.iso(at),
                    (double) five[0],
                    (double) five[1],
                    (double) five[2],
                    (double) five[3],
                    (double) five[4],
                    (double) (five[0] + five[1]),
                    (double) (five[3] + five[4]),
                    all ? (double) untracked : null,
                    null,
                    sample,
                    false);
        }
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(at),
                CoverageShares.percent(five[0], denominator),
                CoverageShares.percent(five[1], denominator),
                CoverageShares.percent(five[2], denominator),
                CoverageShares.percent(five[3], denominator),
                CoverageShares.percent(five[4], denominator),
                CoverageShares.percent(five[0] + five[1], denominator),
                CoverageShares.percent(five[3] + five[4], denominator),
                all ? CoverageShares.percent(untracked, denominator) : null,
                null,
                sample,
                false);
    }

    private static Double mean(double fractionSum, int included) {
        double value = fractionSum * 100.0 / included;
        return Double.isFinite(value) ? value : null;
    }

    private static ManagementCoverageHistoryPointDto empty(Instant at) {
        return new ManagementCoverageHistoryPointDto(
                Rates.iso(at), null, null, null, null, null, null, null, null, null, 0, false);
    }
}
