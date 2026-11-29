package com.newsrater.ingest.fetch;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.ingest.PreparedItem;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Classpath fixture. Applying the same file twice leaves the same facts and bridges. */
@Component
public class FixtureParser {

    private final ObjectMapper mapper = new ObjectMapper();

    public byte[] read(String endpoint) {
        if (endpoint == null || !endpoint.startsWith("classpath:")) {
            throw new IngestFetchException("fixture-path");
        }
        String path = endpoint.substring("classpath:".length());
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IngestFetchException("fixture-missing");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IngestFetchException("fixture-missing");
        }
    }

    public List<PreparedItem> items(byte[] body) {
        try {
            FixtureFile file = mapper.readValue(body, FixtureFile.class);
            List<PreparedItem> items = new ArrayList<>();
            if (file.items() == null) {
                return items;
            }
            for (FixtureItem item : file.items()) {
                items.add(new PreparedItem(
                        item.dedupKey(),
                        item.canonicalUrl(),
                        item.headline(),
                        item.excerpt(),
                        item.imageUrl(),
                        item.byline(),
                        item.body(),
                        parse(item.publishedAt()),
                        parse(item.contentUpdatedAt()),
                        null));
            }
            return items;
        } catch (IOException e) {
            throw new IngestFetchException("fixture-parse");
        }
    }

    private static Instant parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Instant.parse(value.trim());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record FixtureFile(List<FixtureItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record FixtureItem(
            String dedupKey,
            String canonicalUrl,
            String headline,
            String excerpt,
            String imageUrl,
            String byline,
            String body,
            String publishedAt,
            String contentUpdatedAt
    ) {
    }
}
