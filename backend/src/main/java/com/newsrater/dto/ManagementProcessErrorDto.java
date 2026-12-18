package com.newsrater.dto;

/**
 * A recent error. subject is a feed code or job name. technical is raw detail for the disclosure.
 */
public record ManagementProcessErrorDto(
        String at,
        String subject,
        String code,
        String technical
) {
}
