package com.newsrater.dto;

import java.util.List;

/** Signed-in reader. {@code topicIds} follow the desk order in the client catalog. */
public record AccountDto(
        String email,
        String onboarding,
        List<String> topicIds
) {
}
