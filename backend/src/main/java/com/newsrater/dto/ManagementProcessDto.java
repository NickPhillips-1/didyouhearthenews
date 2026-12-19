package com.newsrater.dto;

import java.util.List;

/**
 * One process on System health. completed, failed, and waiting cover {@code window} and are null
 * when the process does not record them. A zero is a real zero. errorRate is null when the
 * denominator was not recorded or nothing was attempted. technical is raw detail for the disclosure.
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
        String technical,
        String reason,
        Long oldestPendingMs,
        Long lastDurationMs,
        String lastCheckedAt,
        Double errorRate,
        Long inProgress,
        String window,
        String countUnit,
        boolean critical
) {
}
