package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogDeskTest {

    @Test
    void aRetiredDeskHeadlineIsExcludedAndACatalogKeywordStays() {
        assertThat(CatalogDesk.excluded("Senate passes the farm bill")).isFalse();
        assertThat(CatalogDesk.excluded("Ukraine and Russia extend the grain corridor deal")).isTrue();
        assertThat(CatalogDesk.excluded("The Best New Restaurants in New York for 2026")).isTrue();
        assertThat(CatalogDesk.excluded("Climate talks open")).isTrue();
        assertThat(CatalogDesk.excluded("Nvidia ships a new AI chip")).isFalse();
        assertThat(CatalogDesk.excluded("Federal Reserve holds interest rates as inflation cools")).isFalse();
        assertThat(CatalogDesk.excluded("Stock market rises on jobs data")).isFalse();
        assertThat(CatalogDesk.excluded("Congress debates AI regulation after the latest vote")).isFalse();
        assertThat(CatalogDesk.excluded("Push to ban lawmakers from buying stocks stalls in Senate")).isFalse();
        assertThat(CatalogDesk.excluded("Today's NYT Mini Crossword Answers")).isTrue();
        assertThat(CatalogDesk.excluded("Recent headline")).isFalse();
        assertThat(CatalogDesk.excluded("Verify story")).isFalse();
        assertThat(CatalogDesk.excluded("The Best New Albums of 2026")).isTrue();
        assertThat(CatalogDesk.excluded("Hollywood studios delay the summer movie slate")).isFalse();
        assertThat(CatalogDesk.excluded("Netflix renews the television series for another season")).isFalse();
        assertThat(CatalogDesk.musicPublisher("https://www.billboard.com/music/hot-100")).isTrue();
        assertThat(CatalogDesk.musicPublisher("https://pitchfork.com/news/example")).isTrue();
        assertThat(CatalogDesk.musicPublisher("https://www.rollingstone.com/politics/example")).isTrue();
        assertThat(CatalogDesk.musicPublisher("https://www.nytimes.com/2026/12/16/us/politics/senate-vote.html")).isFalse();
    }
}
