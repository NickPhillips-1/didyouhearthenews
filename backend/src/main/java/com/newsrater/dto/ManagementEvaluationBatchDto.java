package com.newsrater.dto;

import java.util.List;

/**
 * Today's pairs. date is the local sampling date (yyyy-MM-dd). status is READY, NOT_READY, or NO_DATA.
 * matched and differed compare a SAME or DIFFERENT answer with the prediction stored when the pair
 * was drawn. They describe today's sample only. They are not precision or recall. unsure and skipped
 * stay out of both.
 */
public record ManagementEvaluationBatchDto(
        String date,
        String status,
        int target,
        int answered,
        int remaining,
        int matched,
        int differed,
        int unsure,
        int skipped,
        List<ManagementEvaluationPairDto> pairs
) {
}
