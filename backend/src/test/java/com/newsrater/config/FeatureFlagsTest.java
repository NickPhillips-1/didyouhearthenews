package com.newsrater.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FeatureFlagsTest {

    @Test
    void ingestDefaultsOffIncludingCanary() throws Exception {
        assertThat(new FeatureFlags().isIngest()).isFalse();
        String main = Files.readString(Path.of("src/main/resources/application.properties"));
        String canary = Files.readString(Path.of("src/main/resources/application-canary.properties"));
        assertThat(main).contains("news-rater.flags.ingest=false");
        assertThat(canary).contains("news-rater.flags.ingest=false");
    }
}
