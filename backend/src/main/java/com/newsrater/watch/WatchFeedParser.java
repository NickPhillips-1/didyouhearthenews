package com.newsrater.watch;

import com.newsrater.ingest.fetch.HttpsFetchClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/** YouTube's public Atom feed. Entries that are not the program itself are dropped. */
@Component
public class WatchFeedParser {

    public List<ParsedClip> parse(byte[] body, WatchSeries series) {
        List<ParsedClip> clips = new ArrayList<>();
        for (Element entry : HttpsFetchClient.xml(body).select("entry")) {
            ParsedClip clip = clip(entry, series);
            if (clip != null) {
                clips.add(clip);
            }
        }
        return clips;
    }

    private static ParsedClip clip(Element entry, WatchSeries series) {
        String videoId = text(entry, "videoId");
        if (!WatchCatalog.videoId(videoId)) {
            return null;
        }
        String title = directText(entry, "title");
        if (!accepts(title, series)) {
            return null;
        }
        String cleaned = title.replaceAll("\\s+", " ").trim();
        if (cleaned.length() > 4000) {
            cleaned = cleaned.substring(0, 4000);
        }
        return new ParsedClip(
                videoId,
                series.code(),
                cleaned,
                watchUrl(directLink(entry), videoId),
                image(entry),
                published(entry));
    }

    static boolean accepts(String title, WatchSeries series) {
        if (title == null || title.isBlank()) {
            return false;
        }
        String haystack = series.caseSensitive() ? title : title.toLowerCase(Locale.ROOT);
        boolean included = false;
        for (String needle : series.titleIncludes()) {
            String probe = series.caseSensitive() ? needle : needle.toLowerCase(Locale.ROOT);
            if (haystack.contains(probe)) {
                included = true;
                break;
            }
        }
        if (!included) {
            return false;
        }
        String lower = title.toLowerCase(Locale.ROOT);
        for (String exclude : series.titleExcludes()) {
            if (lower.contains(exclude.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    private static String watchUrl(String href, String videoId) {
        if (href != null && href.startsWith("https://www.youtube.com/") && href.contains(videoId)) {
            return href;
        }
        return "https://www.youtube.com/watch?v=" + videoId;
    }

    private static String image(Element entry) {
        for (Element element : entry.getAllElements()) {
            if (!tagIs(element, "thumbnail")) {
                continue;
            }
            String url = element.attr("url").trim();
            if (url.startsWith("https://") && url.length() <= 2000) {
                return url;
            }
        }
        return null;
    }

    private static Instant published(Element entry) {
        String value = directText(entry, "published");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String directLink(Element entry) {
        for (Element child : entry.children()) {
            if (tagIs(child, "link") && "alternate".equals(child.attr("rel"))) {
                String href = child.attr("href").trim();
                if (!href.isBlank()) {
                    return href;
                }
            }
        }
        return null;
    }

    private static String directText(Element entry, String localName) {
        for (Element child : entry.children()) {
            if (tagIs(child, localName)) {
                return child.text();
            }
        }
        return null;
    }

    private static String text(Element entry, String localName) {
        for (Element element : entry.getAllElements()) {
            if (tagIs(element, localName)) {
                String value = element.text();
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
        }
        return null;
    }

    private static boolean tagIs(Element element, String localName) {
        String tag = element.tagName();
        int colon = tag.lastIndexOf(':');
        String local = colon >= 0 ? tag.substring(colon + 1) : tag;
        return local.equalsIgnoreCase(localName);
    }
}
