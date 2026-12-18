package com.newsrater.dto;

import java.util.List;

/**
 * Today's pairs. date is the local sampling date (yyyy-MM-dd). status is READY, NOT_READY, or NO_DATA.
 */
public record ManagementEvaluationBatchDto(
        String date,
        String status,
        int target,
        int answered,
        int remaining,
        List<ManagementEvaluationPairDto> pairs
) {
}
