package com.newsrater.watch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.fetch.IngestFetchException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WatchFeedParserTest {

    private final WatchFeedParser parser = new WatchFeedParser();
    private final byte[] feed = resource("/watch/feed.xml");

    @Test
    void catalogPointsAtTheSeriesFeeds() {
        assertThat(WatchCatalog.series()).extracting(WatchSeries::code)
                .containsExactly(
                        "tiny-desk",
                        "kexp",
                        "colors",
                        "audiotree",
                        "like-a-version",
                        "news-hour",
                        "meet-the-press",
                        "face-the-nation",
                        "frontline");
        assertThat(series("tiny-desk").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?channel_id=UC4eYXhJI4-7wSWc8UNRwD4A");
        assertThat(series("tiny-desk").titleIncludes()).containsExactly("Tiny Desk Concert");
        assertThat(series("kexp").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?channel_id=UC3I2GFN_F8WudD_2jUZbojA");
        assertThat(series("kexp").titleIncludes()).containsExactly("Full Performance (Live on KEXP)");
        assertThat(series("colors").titleIncludes()).containsExactly("A COLORS SHOW", "A PERFORMANCE ON COLORS");
        assertThat(series("audiotree").titleIncludes()).containsExactly("Audiotree Live (Full Session)");
        WatchSeries like = series("like-a-version");
        assertThat(like.feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?playlist_id=PLFqO_oqoHHMxJOLFWik8IZaxQkqNJqfMM",
                "https://www.youtube.com/feeds/videos.xml?channel_id=UCd2KNtfphz8HvYzM4pwtHmg");
        assertThat(like.caseSensitive()).isTrue();
        assertThat(like.titleIncludes()).containsExactly("Like A Version");
        assertThat(like.titleExcludes()).containsExactly("Interview");
        assertThat(series("news-hour").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?playlist_id=PLgawtcOBBjr9w4YGiJrPD8f6MXTCIUfK9");
        assertThat(series("news-hour").titleIncludes()).containsExactly("PBS News Hour full episode");
        assertThat(series("meet-the-press").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?playlist_id=PL0tDb4jw6kPzzvIBrLUGHUkVkj3oIz-eY");
        assertThat(series("meet-the-press").titleIncludes()).containsExactly("Meet the Press Full Episode");
        assertThat(series("face-the-nation").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?playlist_id=PLiBCWgmydwnQybuAbfT7CKH9m7WkojSUl");
        assertThat(series("face-the-nation").titleIncludes()).containsExactly("Face the Nation Full Broadcast");
        assertThat(series("frontline").feedUrls()).containsExactly(
                "https://www.youtube.com/feeds/videos.xml?playlist_id=PL_pPc6-qR9ZwlDyyk6o-X_gib47lpqlGP");
        assertThat(series("frontline").titleIncludes()).containsExactly("full documentary");
        assertThat(series("frontline").titleExcludes()).containsExactly("Trailer");
    }

    @Test
    void keepsFullPoliticalProgramsAndDropsClips() {
        assertThat(WatchFeedParser.accepts(
                "PBS News Hour full episode, Dec. 4, 2026", series("news-hour"))).isTrue();
        assertThat(WatchFeedParser.accepts(
                "WATCH: Senate Democratic leader Chuck Schumer says he will not seek reelection",
                series("news-hour"))).isFalse();
        assertThat(WatchFeedParser.accepts(
                "Meet the Press Full Episode — December 6", series("meet-the-press"))).isTrue();
        assertThat(WatchFeedParser.accepts(
                "Todd Blanche says he does not believe Jensen Huang broke laws: Full interview",
                series("meet-the-press"))).isFalse();
        assertThat(WatchFeedParser.accepts(
                "Sen. Chris Van Hollen, Kevin Hassett, more | Face the Nation Full Broadcast - Nov. 29, 2026",
                series("face-the-nation"))).isTrue();
        assertThat(WatchFeedParser.accepts(
                "Face the Nation: Delangue, GOP lawmaker panel", series("face-the-nation"))).isFalse();
        assertThat(WatchFeedParser.accepts(
                "Inside the Fight For Yemen (full documentary) | FRONTLINE (PBS)", series("frontline"))).isTrue();
        assertThat(WatchFeedParser.accepts(
                "Inside the Fight For Yemen (full documentary) | Trailer | FRONTLINE", series("frontline"))).isFalse();
    }

    @Test
    void keepsThePerformanceAndDropsPromosClipsAndInterviews() {
        assertThat(parser.parse(feed, series("tiny-desk")))
                .singleElement()
                .satisfies(clip -> {
                    assertThat(clip.videoId()).isEqualTo("5E-yIjq2U-8");
                    assertThat(clip.seriesCode()).isEqualTo("tiny-desk");
                    assertThat(clip.title()).isEqualTo("Interpol: Tiny Desk Concert");
                    assertThat(clip.watchUrl()).isEqualTo("https://www.youtube.com/watch?v=5E-yIjq2U-8");
                    assertThat(clip.imageUrl()).isEqualTo("https://i2.ytimg.com/vi/5E-yIjq2U-8/hqdefault.jpg");
                    assertThat(clip.publishedAt()).isEqualTo(Instant.parse("2026-12-03T10:00:33Z"));
                });
        assertThat(parser.parse(feed, series("kexp"))).extracting(ParsedClip::videoId)
                .containsExactly("ZlzHXgDY2mU");
        assertThat(parser.parse(feed, series("colors"))).extracting(ParsedClip::videoId)
                .containsExactly("Q1M5Z_S_4CU", "3O7ke49wUR0");
        assertThat(parser.parse(feed, series("audiotree"))).extracting(ParsedClip::videoId)
                .containsExactly("R5GhYm4PgpM");
        assertThat(parser.parse(feed, series("like-a-version"))).extracting(ParsedClip::videoId)
                .containsExactly("GCyP4eep6kA");
    }

    @Test
    void refusesADocumentType() {
        byte[] body = "<!DOCTYPE foo><feed></feed>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> parser.parse(body, series("tiny-desk")))
                .isInstanceOf(IngestFetchException.class);
    }

    private static WatchSeries series(String code) {
        return WatchCatalog.series().stream()
                .filter(series -> series.code().equals(code))
                .findFirst()
                .orElseThrow();
    }

    private static byte[] resource(String path) {
        try (InputStream in = WatchFeedParserTest.class.getResourceAsStream(path)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
