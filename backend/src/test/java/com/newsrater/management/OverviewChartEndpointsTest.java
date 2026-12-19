package com.newsrater.management;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Overview charts on an empty database: an administrator may read them, a reader may not, and a
 * missing history is empty series rather than invented zeros or percentages.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:overview-chart;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.flags.monitoring=false",
        "news-rater.admin.emails=admin@example.test",
        "server.port=0"
})
@AutoConfigureMockMvc
class OverviewChartEndpointsTest {

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void clean() {
        // Nothing to seed: a fresh database is the empty-state contract.
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anonymousIsAskedToSignInAndAReaderIsRefused() throws Exception {
        mvc.perform(get("/api/management/dashboard/chart")).andExpect(status().isUnauthorized());
        MockHttpSession reader = ManagementFixtures.signup(mvc, "reader@example.test");
        mvc.perform(get("/api/management/dashboard/chart").session(reader)).andExpect(status().isForbidden());
    }

    @Test
    void emptyDatabaseHasZeroCurrentAndNoInventedChange() throws Exception {
        MockHttpSession admin = ManagementFixtures.signup(mvc, "admin@example.test");
        mvc.perform(get("/api/management/dashboard/chart")
                        .param("metric", "published_stories")
                        .param("range", "7d")
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metric").value("published_stories"))
                .andExpect(jsonPath("$.range").value("7d"))
                .andExpect(jsonPath("$.bucket").value("DAY"))
                .andExpect(jsonPath("$.unit").value("COUNT"))
                .andExpect(jsonPath("$.current").value(0.0))
                .andExpect(jsonPath("$.changePct").doesNotExist())
                .andExpect(jsonPath("$.series").isArray())
                .andExpect(jsonPath("$.left").isArray())
                .andExpect(jsonPath("$.center").isArray())
                .andExpect(jsonPath("$.right").isArray());
        mvc.perform(get("/api/management/dashboard/chart")
                        .param("metric", "nonsense")
                        .session(admin))
                .andExpect(status().isBadRequest());
    }
}
