package com.newsrater.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:office-api;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.watch=false",
        "news-rater.flags.watch-seed=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=true",
        "server.port=0"
})
@AutoConfigureMockMvc
class OfficeControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void rosterIsTheSeedAndHasNoBiasFields() throws Exception {
        mvc.perform(get("/api/office"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.holders.length()").value(6))
                .andExpect(jsonPath("$.changes").doesNotExist())
                .andExpect(jsonPath("$.chambers.length()").value(2))
                .andExpect(jsonPath("$.chambers[0].body").value("SENATE"))
                .andExpect(jsonPath("$.chambers[0].complete").value(false))
                .andExpect(jsonPath("$.chambers[0].vacant").value(0))
                .andExpect(jsonPath("$.chambers[0].seatedVoting").value(1))
                .andExpect(jsonPath("$.chambers[0].votingSeats").value(100))
                .andExpect(jsonPath("$.chambers[0].majorityThreshold").value(51))
                .andExpect(jsonPath("$.chambers[0].majorityParty").value(nullValue()))
                .andExpect(jsonPath("$.chambers[0].caucus").doesNotExist())
                .andExpect(jsonPath("$.chambers[0].parties[0].party").value("Democratic"))
                .andExpect(jsonPath("$.chambers[0].parties[0].count").value(1))
                .andExpect(jsonPath("$.chambers[1].body").value("HOUSE"))
                .andExpect(jsonPath("$.chambers[1].complete").value(false))
                .andExpect(jsonPath("$.chambers[1].vacant").value(0))
                .andExpect(jsonPath("$.chambers[1].majorityParty").value(nullValue()))
                .andExpect(jsonPath("$.chambers[1].votingSeats").value(435))
                .andExpect(jsonPath("$.chambers[1].majorityThreshold").value(218))
                .andExpect(jsonPath("$.chambers[1].parties[0].party").value("Republican"))
                .andExpect(jsonPath("$.syncedAt").isNotEmpty())
                .andExpect(content().string(containsString("Donald J. Trump")))
                .andExpect(content().string(containsString("JD Vance")))
                .andExpect(content().string(containsString("Marco Rubio")))
                .andExpect(content().string(containsString("John G. Roberts, Jr.")))
                .andExpect(content().string(containsString("Charles E. Schumer")))
                .andExpect(content().string(containsString("Mike Johnson")))
                .andExpect(content().string(not(containsString("leftPct"))))
                .andExpect(content().string(not(containsString("bias"))));
    }
}
