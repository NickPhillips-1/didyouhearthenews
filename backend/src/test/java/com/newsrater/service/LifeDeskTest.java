package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LifeDeskTest {

    @Test
    void aLifeDeskHeadlineIsExcludedAndALongerNewsKeywordStays() {
        assertThat(LifeDesk.excluded(
                "Buffalo vs. North Texas prediction, pick: Back the Bulls to cover in Tuesday's Frisco Football Classic"))
                .isTrue();
        assertThat(LifeDesk.excluded("The Best New Restaurants in New York for 2026")).isTrue();
        assertThat(LifeDesk.excluded("Broward School Board approves nine school closures")).isTrue();
        assertThat(LifeDesk.excluded("Riley Green says watching Ella Langley's rise in country music has been 'pretty amazing'"))
                .isTrue();
        assertThat(LifeDesk.excluded("Movie stars, skeptics square off over federal film tax credit")).isFalse();
        assertThat(LifeDesk.excluded("Senate passes the aviation safety bill")).isFalse();
        assertThat(LifeDesk.excluded("Elena Kagan questions the lawyer")).isFalse();
        assertThat(LifeDesk.excluded("Ukraine and Russia extend the grain corridor deal")).isTrue();
        assertThat(LifeDesk.excluded("Congress debates aid to Ukraine after the latest vote")).isFalse();
    }
}
