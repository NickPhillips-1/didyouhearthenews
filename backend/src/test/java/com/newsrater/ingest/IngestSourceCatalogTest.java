package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** The configured source list is empty. A new outlet is added as news-rater.ingest.sources[n]. */
class IngestSourceCatalogTest {

    @Test
    void sourceListIsEmpty() throws IOException {
        Properties props = new Properties();
        try (InputStream in = IngestSourceCatalogTest.class.getResourceAsStream("/application.properties")) {
            assertThat(in).isNotNull();
            props.load(in);
        }
        assertThat(props.stringPropertyNames())
                .noneMatch(key -> key.startsWith("news-rater.ingest.sources["));
    }
}
