package com.newsrater.dto;

/**
 * Body of a settings update. The server rejects a value outside 10 to 20.
 */
public record ManagementEvaluationSettingsRequest(
        int dailyPairs
) {
}
