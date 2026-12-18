package com.newsrater.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:management-auth;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "news-rater.admin.emails=admin@example.test",
        "server.port=0"
})
@AutoConfigureMockMvc
class ManagementAccessTest {

    private static final String PASSWORD = "NewsRater123!";

    @Autowired
    private MockMvc mvc;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void readerIsForbiddenAndAdminCanReadButNotWrite() throws Exception {
        mvc.perform(get("/api/cluster/watch"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/cluster/review"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/management/overview"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/management/access"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedIn").value(false))
                .andExpect(jsonPath("$.admin").value(false));

        MockHttpSession reader = session(signup("reader@example.test"));
        mvc.perform(get("/api/cluster/watch").session(reader))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Administrators only."));
        mvc.perform(get("/api/cluster/review").session(reader))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/management/overview").session(reader))
                .andExpect(status().isForbidden());

        MockHttpSession admin = session(signup("admin@example.test"));
        mvc.perform(get("/api/cluster/watch").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get("/api/management/overview").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.clusterEnabled").value(false))
                .andExpect(jsonPath("$.writesEnabled").value(false));
        mvc.perform(get("/api/management/sources").session(admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/management/queue").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mvc.perform(get("/api/management/series").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accuracy").value("Insufficient evaluation data"))
                .andExpect(jsonPath("$.clusteringPrecision").value("Insufficient evaluation data"));
        mvc.perform(post("/api/cluster/review/1/approve")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Production changes are off."));
        mvc.perform(post("/api/management/actions")
                        .session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RETRY\",\"reason\":\"catch up\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Production changes are off."));
    }

    private MvcResult signup(String email) throws Exception {
        return mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private static MockHttpSession session(MvcResult result) {
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        return session;
    }
}
