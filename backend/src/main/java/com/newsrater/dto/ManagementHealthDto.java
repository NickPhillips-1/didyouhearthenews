package com.newsrater.dto;

import java.util.List;

/**
 * System health. processes are in ManagementProcessCode order.
 */
public record ManagementHealthDto(
        String asOf,
        List<ManagementProcessDto> processes
) {
}
