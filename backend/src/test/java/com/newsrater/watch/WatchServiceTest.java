package com.newsrater.watch;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.newsrater.dto.WatchClipDto;
import com.newsrater.ingest.IngestTestBox;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.IngestFetchException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class WatchServiceTest {

    @Test
    void shelfKeepsTwoPerSeriesAndHasNoBiasFields() throws Exception {
        WatchStore store = store();
        store.upsert(List.of(
                clip("tiny-desk-c", "tiny-desk", "Third", instant("2026-12-05T00:00:00Z")),
                clip("tiny-desk-b", "tiny-desk", "Second", instant("2026-12-04T00:00:00Z")),
                clip("tiny-desk-a", "tiny-desk", "First", instant("2026-12-02T00:00:00Z")),
                clip("kexp-live-a", "kexp", "KEXP newer", instant("2026-12-03T00:00:00Z")),
                clip("kexp-live-b", "kexp", "KEXP older", instant("2026-12-01T00:00:00Z")),
                clip("colors-show", "colors", "COLORS show", instant("2026-11-01T00:00:00Z")),
                clip("not-an-id", "colors", "Dropped", instant("2026-12-06T00:00:00Z"))));
        store.upsert(List.of(clip("tiny-desk-c", "tiny-desk", "Third retitled", instant("2026-12-05T00:00:00Z"))));

        List<WatchClipDto> shelf = new WatchService(store, new WatchFeedParser(), url -> {
            throw new AssertionError(url);
        }).shelf();

        assertThat(shelf).extracting(WatchClipDto::videoId)
                .containsExactly("tiny-desk-c", "tiny-desk-b", "kexp-live-a", "kexp-live-b", "colors-show");
        assertThat(shelf.get(0).title()).isEqualTo("Third retitled");
        assertThat(shelf.get(0).seriesName()).isEqualTo("Tiny Desk");
        assertThat(shelf.get(0).embedUrl()).isEqualTo("https://www.youtube-nocookie.com/embed/tiny-desk-c");
        String json = JsonMapper.builder().findAndAddModules().build().writeValueAsString(shelf.get(0));
        assertThat(json).doesNotContain("bias", "distribution", "leftPct");
    }

    @Test
    void seedFillsOnlyAnEmptySeries() {
        WatchStore store = store();
        store.upsert(List.of(clip("already", "tiny-desk", "Already here", instant("2026-01-01T00:00:00Z"))));

        assertThat(store.seedMissing(WatchCatalog.readSeed())).isEqualTo(8);
        assertThat(store.shelf(10))
                .filteredOn(clip -> clip.seriesCode().equals("tiny-desk"))
                .extracting(ParsedClip::title)
                .containsExactly("Already here");
        assertThat(store.shelf(10)).extracting(ParsedClip::seriesCode)
                .contains(
                        "tiny-desk",
                        "kexp",
                        "colors",
                        "audiotree",
                        "like-a-version",
                        "news-hour",
                        "meet-the-press",
                        "face-the-nation",
                        "frontline");
        assertThat(WatchCatalog.readSeed()).extracting(ParsedClip::videoId)
                .contains("5E-yIjq2U-8", "JLH7FSxCaGI", "AWrPq0ZXaGM", "rcyx0JvdLx4", "eNeKtj1oNac");
    }

    @Test
    void aFailedFeedDoesNotDropTheOthers() throws Exception {
        byte[] body = resource("/watch/feed.xml");
        WatchStore store = store();
        WatchFetch fetch = url -> {
            if (url.contains("UC4eYXhJI4-7wSWc8UNRwD4A") || url.contains("UC2Qw1dzXDBAZPwS7zm37g8g")) {
                return new FetchResponse(200, body, null, null, url);
            }
            if (url.contains("UC3I2GFN_F8WudD_2jUZbojA")) {
                throw new IngestFetchException("fetch-failed");
            }
            return new FetchResponse(503, new byte[0], null, null, url);
        };
        new WatchService(store, new WatchFeedParser(), fetch).poll();

        assertThat(store.shelf(10)).extracting(ParsedClip::videoId)
                .contains("5E-yIjq2U-8", "Q1M5Z_S_4CU", "3O7ke49wUR0")
                .doesNotContain("4igifeHlQRA", "ZlzHXgDY2mU", "Xf74Z12hvV8");
    }

    private static WatchStore store() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        return new WatchStore(new JdbcTemplate(dataSource));
    }

    private static ParsedClip clip(String videoId, String series, String title, Instant published) {
        return new ParsedClip(
                videoId,
                series,
                title,
                "https://www.youtube.com/watch?v=" + videoId,
                null,
                published);
    }

    private static Instant instant(String value) {
        return Instant.parse(value);
    }

    private static byte[] resource(String path) throws IOException {
        try (InputStream in = WatchServiceTest.class.getResourceAsStream(path)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }
}
