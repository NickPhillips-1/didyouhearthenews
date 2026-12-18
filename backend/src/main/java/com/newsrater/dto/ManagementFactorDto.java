package com.newsrater.dto;

/**
 * A possible contributing factor for a change. code is a ManagementFactorCode. subject is a news
 * source name or version id when the code needs one. count and at are optional numbers for the sentence.
 */
public record ManagementFactorDto(
        String code,
        String subject,
        Long count,
        String at
) {
}
