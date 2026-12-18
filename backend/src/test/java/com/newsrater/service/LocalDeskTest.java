package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LocalDeskTest {

    @Test
    void axiosCityDeskPathsAreExcluded() {
        assertThat(LocalDesk.excludedUrl(
                "https://axios.com/local/salt-lake-city/2026/12/17/salt-lake-median-mortgage-doubles-interest-rates"))
                .isTrue();
        assertThat(LocalDesk.excludedUrl(
                "https://www.axios.com/local/boston/2026/12/17/boston-white-christmas-snow-forecast-2026"))
                .isTrue();
        assertThat(LocalDesk.excludedUrl(
                "https://www.axios.com/2026/11/30/democrats-border-immigration-asylum"))
                .isFalse();
        assertThat(LocalDesk.excludedUrl("https://example.com/politics/school-board-budget")).isFalse();
    }
}