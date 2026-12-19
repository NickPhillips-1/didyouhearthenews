package com.newsrater.dto;

import java.util.List;

/**
 * Technical detail for one service. upstream and downstream are process codes.
 * configuration omits secrets. jobsNote explains when this step has no job rows of its own.
 */
public record ManagementServiceDetailDto(
        String code,
        String version,
        String configuration,
        List<String> upstream,
        List<String> downstream,
        List<ManagementJobDto> jobs,
        String jobsNote
) {
}
