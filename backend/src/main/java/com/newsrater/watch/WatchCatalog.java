package com.newsrater.watch;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Performance series, political programs, and the checked-in shelf.
 * YouTube's Atom feed returns about fifteen entries and no older pages, so each
 * series points at a feed whose recent entries are the programs themselves.
 * The all-time Like A Version playlist feed is stuck on a 2023 bulk date, so the
 * current-year playlist is the source, with the triple j channel kept only as a
 * filtered second feed for a performance that has not entered that window yet.
 * Political series use the full-episode or full-documentary playlist. The channel
 * feed is mostly segments, interviews, and promos.
 */
public final class WatchCatalog {

    private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");

    private static final List<WatchSeries> SERIES = List.of(
            new WatchSeries(
                    "tiny-desk",
                    "Tiny Desk",
                    List.of("https://www.youtube.com/feeds/videos.xml?channel_id=UC4eYXhJI4-7wSWc8UNRwD4A"),
                    List.of("Tiny Desk Concert"),
                    List.of(),
                    false),
            new WatchSeries(
                    "kexp",
                    "KEXP Live",
                    List.of("https://www.youtube.com/feeds/videos.xml?channel_id=UC3I2GFN_F8WudD_2jUZbojA"),
                    List.of("Full Performance (Live on KEXP)"),
                    List.of(),
                    false),
            new WatchSeries(
                    "colors",
                    "COLORS",
                    List.of("https://www.youtube.com/feeds/videos.xml?channel_id=UC2Qw1dzXDBAZPwS7zm37g8g"),
                    List.of("A COLORS SHOW", "A PERFORMANCE ON COLORS"),
                    List.of(),
                    false),
            new WatchSeries(
                    "audiotree",
                    "Audiotree Live",
                    List.of("https://www.youtube.com/feeds/videos.xml?channel_id=UCWjmAUHmajb1-eo5WKk_22A"),
                    List.of("Audiotree Live (Full Session)"),
                    List.of(),
                    false),
            new WatchSeries(
                    "like-a-version",
                    "Like A Version",
                    List.of(
                            "https://www.youtube.com/feeds/videos.xml?playlist_id=PLFqO_oqoHHMxJOLFWik8IZaxQkqNJqfMM",
                            "https://www.youtube.com/feeds/videos.xml?channel_id=UCd2KNtfphz8HvYzM4pwtHmg"),
                    List.of("Like A Version"),
                    List.of("Interview"),
                    true),
            new WatchSeries(
                    "news-hour",
                    "PBS News Hour",
                    List.of("https://www.youtube.com/feeds/videos.xml?playlist_id=PLgawtcOBBjr9w4YGiJrPD8f6MXTCIUfK9"),
                    List.of("PBS News Hour full episode"),
                    List.of(),
                    false),
            new WatchSeries(
                    "meet-the-press",
                    "Meet the Press",
                    List.of("https://www.youtube.com/feeds/videos.xml?playlist_id=PL0tDb4jw6kPzzvIBrLUGHUkVkj3oIz-eY"),
                    List.of("Meet the Press Full Episode"),
                    List.of(),
                    false),
            new WatchSeries(
                    "face-the-nation",
                    "Face the Nation",
                    List.of("https://www.youtube.com/feeds/videos.xml?playlist_id=PLiBCWgmydwnQybuAbfT7CKH9m7WkojSUl"),
                    List.of("Face the Nation Full Broadcast"),
                    List.of(),
                    false),
            new WatchSeries(
                    "frontline",
                    "FRONTLINE",
                    List.of("https://www.youtube.com/feeds/videos.xml?playlist_id=PL_pPc6-qR9ZwlDyyk6o-X_gib47lpqlGP"),
                    List.of("full documentary"),
                    List.of("Trailer"),
                    false));

    private WatchCatalog() {
    }

    public static List<WatchSeries> series() {
        return SERIES;
    }

    public static String name(String code) {
        for (WatchSeries series : SERIES) {
            if (series.code().equals(code)) {
                return series.name();
            }
        }
        return code;
    }

    public static boolean videoId(String value) {
        return value != null && VIDEO_ID.matcher(value).matches();
    }

    public static String embedUrl(String videoId) {
        return "https://www.youtube-nocookie.com/embed/" + videoId;
    }

    /** One checked-in clip per series, copied from a real feed response. */
    public static List<ParsedClip> readSeed() {
        try (InputStream in = WatchCatalog.class.getResourceAsStream("/watch/shelf.json")) {
            if (in == null) {
                throw new IllegalStateException("watch seed missing");
            }
            ParsedClip[] clips = JsonMapper.builder()
                    .findAndAddModules()
                    .build()
                    .readValue(in, ParsedClip[].class);
            return List.of(clips);
        } catch (IOException e) {
            throw new IllegalStateException("watch seed unreadable", e);
        }
    }
}
