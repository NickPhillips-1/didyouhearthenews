package com.newsrater.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
        "spring.datasource.url=jdbc:h2:mem:account;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "server.port=0"
})
@AutoConfigureMockMvc
class AccountControllerTest {

    private static final String PASSWORD = "NewsRater123!";

    @Autowired
    private MockMvc mvc;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anonymousMeIsNoContentAndStoriesStayOpen() throws Exception {
        mvc.perform(get("/api/account/me"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/stories"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/account/onboarding")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topicIds\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Sign in to continue."));
        mvc.perform(post("/api/account/finish")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Sign in to continue."));
        mvc.perform(post("/api/account/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void signupRejectsAShortPasswordALongPasswordAndABadEmail() throws Exception {
        mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"short@example.test","password":"short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be 8 to 72 characters."));

        mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"long@example.test","password":"%s"}
                                """.formatted("a".repeat(73))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be 8 to 72 characters."));

        mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":"%s"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Enter a valid email."));
    }

    @Test
    void signupWithVerificationOriginIsCreatedAndKeepsTheSession() throws Exception {
        MvcResult created = mvc.perform(post("/api/account/signup")
                        .header("Origin", "http://127.0.0.1:14200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reader.origin-verify@example.test","password":"%s"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("reader.origin-verify@example.test"))
                .andReturn();
        MockHttpSession session = sessionOf(created);
        mvc.perform(get("/api/account/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("reader.origin-verify@example.test"));
    }

    @Test
    void signupWithDevServerOriginIsCreated() throws Exception {
        mvc.perform(post("/api/account/signup")
                        .header("Origin", "http://localhost:4200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reader.origin-dev@example.test","password":"%s"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("reader.origin-dev@example.test"));
    }

    @Test
    void signupLowercasesEmailAndDuplicateIs409() throws Exception {
        MvcResult created = signup("Reader.Duplicate@Example.TEST");
        assertThat(created.getResponse().getContentAsString()).doesNotContain(PASSWORD);
        MockHttpSession session = sessionOf(created);

        mvc.perform(get("/api/account/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("reader.duplicate@example.test"))
                .andExpect(jsonPath("$.onboarding").value("choose"))
                .andExpect(jsonPath("$.topicIds").isEmpty());

        mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reader.duplicate@example.test","password":"%s"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("That email is already registered."));
    }

    @Test
    void badLoginIs401AndTheBodyDoesNotContainThePassword() throws Exception {
        signup("reader.login-fail@example.test");
        String password = "not-the-right-secret";
        mvc.perform(post("/api/account/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reader.login-fail@example.test","password":"%s"}
                                """.formatted(password)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email or password is incorrect."))
                .andExpect(content().string(not(containsString(password))));

        mvc.perform(post("/api/account/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"missing.person@example.test","password":"%s"}
                                """.formatted(password)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email or password is incorrect."))
                .andExpect(content().string(not(containsString(password))));
    }

    @Test
    void loginChangesTheSessionId() throws Exception {
        MvcResult created = signup("reader.session@example.test");
        MockHttpSession first = sessionOf(created);
        String firstId = first.getId();

        MvcResult login = mvc.perform(post("/api/account/login")
                        .session(first)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reader.session@example.test","password":"%s"}
                                """.formatted(PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("choose"))
                .andReturn();
        MockHttpSession second = sessionOf(login);
        assertThat(second.getId()).isNotEqualTo(firstId);
    }

    @Test
    void onboardingReachesReadyFinishReachesDoneAndLogoutClearsTheSession() throws Exception {
        MvcResult created = signup("reader.onboarding@example.test");
        MockHttpSession session = sessionOf(created);

        mvc.perform(put("/api/account/onboarding")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topicIds\":[\"congress\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("That desk is not on the list."));

        mvc.perform(get("/api/account/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("choose"));

        mvc.perform(put("/api/account/onboarding")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topicIds\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("ready"))
                .andExpect(jsonPath("$.topicIds").isEmpty());

        mvc.perform(put("/api/account/onboarding")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topicIds\":[\"media\",\"business\",\"technology\",\"politics\",\"economy\",\"economy\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("ready"))
                .andExpect(jsonPath("$.topicIds[0]").value("technology"))
                .andExpect(jsonPath("$.topicIds[1]").value("economy"))
                .andExpect(jsonPath("$.topicIds[2]").value("business"))
                .andExpect(jsonPath("$.topicIds[3]").value("politics"))
                .andExpect(jsonPath("$.topicIds[4]").value("media"))
                .andExpect(jsonPath("$.topicIds[5]").doesNotExist());

        mvc.perform(post("/api/account/finish")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("done"))
                .andExpect(jsonPath("$.topicIds[0]").value("technology"));

        mvc.perform(post("/api/account/finish")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarding").value("done"));

        mvc.perform(post("/api/account/logout")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/account/me"))
                .andExpect(status().isNoContent());
    }

    private MvcResult signup(String email) throws Exception {
        return mvc.perform(post("/api/account/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email.trim().toLowerCase()))
                .andExpect(jsonPath("$.onboarding").value("choose"))
                .andExpect(jsonPath("$.topicIds").isEmpty())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();
    }

    private static MockHttpSession sessionOf(MvcResult result) {
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        return session;
    }
}
