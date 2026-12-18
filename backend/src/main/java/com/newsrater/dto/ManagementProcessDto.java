package com.newsrater.dto;

import java.util.List;

/**
 * One process on System health. completed, failed, and waiting cover the last 24 hours and are null
 * when the process does not record them. technical is raw detail for the disclosure.
 */
public record ManagementProcessDto(
        String code,
        String status,
        String lastSuccessAt,
        Long completed,
        Long failed,
        Long waiting,
        Long averageMs,
        List<ManagementProcessErrorDto> recentErrors,
        String technical
) {
}
