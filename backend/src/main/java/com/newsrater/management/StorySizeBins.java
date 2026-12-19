package com.newsrater.management;

import com.newsrater.dto.ManagementSizeBinDto;
import java.util.List;

/**
 * Histogram of how many articles a new story gathered. These bins describe grouping behavior.
 * They are not verified accuracy.
 */
final class StorySizeBins {

    private StorySizeBins() {
    }

    static List<ManagementSizeBinDto> of(List<MonitoringStore.Cohort> cohorts) {
        if (cohorts == null || cohorts.isEmpty()) {
            return List.of();
        }
        long[] counts = new long[6];
        for (MonitoringStore.Cohort cohort : cohorts) {
            int size = Math.max(0, cohort.size());
            int bin = size <= 1 ? 0 : size <= 3 ? 1 : size <= 5 ? 2 : size <= 10 ? 3 : size <= 20 ? 4 : 5;
            counts[bin]++;
        }
        return List.of(
                bin("ONE", 1, 1, counts[0]),
                bin("TWO_TO_THREE", 2, 3, counts[1]),
                bin("FOUR_TO_FIVE", 4, 5, counts[2]),
                bin("SIX_TO_TEN", 6, 10, counts[3]),
                bin("ELEVEN_TO_TWENTY", 11, 20, counts[4]),
                bin("TWENTY_ONE_PLUS", 21, null, counts[5]));
    }

    private static ManagementSizeBinDto bin(String code, int min, Integer max, long stories) {
        return new ManagementSizeBinDto(code, min, max, stories);
    }
}
