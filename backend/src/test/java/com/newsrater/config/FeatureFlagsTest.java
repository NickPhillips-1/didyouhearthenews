package com.newsrater.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FeatureFlagsTest {

    @Test
    void ingestOnInMainOffInCanary() throws Exception {
        assertThat(new FeatureFlags().isIngest()).isFalse();
        assertThat(new FeatureFlags().isCluster()).isFalse();
        assertThat(new FeatureFlags().isWatch()).isFalse();
        assertThat(new FeatureFlags().isWatchSeed()).isFalse();
        assertThat(new FeatureFlags().isOffice()).isFalse();
        assertThat(new FeatureFlags().isOfficeSeed()).isFalse();
        String main = Files.readString(Path.of("src/main/resources/application.properties"));
        String canary = Files.readString(Path.of("src/main/resources/application-canary.properties"));
        assertThat(main).contains("news-rater.flags.ingest=true");
        assertThat(canary).contains("news-rater.flags.ingest=false");
        assertThat(main).contains("news-rater.flags.cluster=false");
        assertThat(canary).contains("news-rater.flags.cluster=false");
        assertThat(main).contains("news-rater.flags.watch=true");
        assertThat(main).contains("news-rater.flags.watch-seed=true");
        assertThat(canary).contains("news-rater.flags.watch=false");
        assertThat(canary).contains("news-rater.flags.watch-seed=false");
        assertThat(main).contains("news-rater.flags.office=true");
        assertThat(main).contains("news-rater.flags.office-seed=true");
        assertThat(canary).contains("news-rater.flags.office=false");
        assertThat(canary).contains("news-rater.flags.office-seed=false");
    }
}
