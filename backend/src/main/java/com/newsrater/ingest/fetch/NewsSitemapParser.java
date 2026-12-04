package com.newsrater.ingest.fetch;

import com.newsrater.ingest.PreparedItem;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * One Google news sitemap. The item key is {@code loc}. A path that starts with an
 * exclude prefix is omitted. It is not a reject, and a later document that omits it
 * is not a delete.
 */
@Component
public class NewsSitemapParser {

    public List<PreparedItem> items(byte[] body, String baseUrl, List<String> excludePaths) {
        Document doc = HttpsFetchClient.xml(body);
        List<PreparedItem> items = new ArrayList<>();
        for (Element url : doc.select("url")) {
            String loc = FeedTexts.text(url, "loc");
            String absolute = FeedTexts.absolute(loc, baseUrl);
            if (excluded(absolute, excludePaths)) {
                continue;
            }
            String publishedRaw = first(
                    descendantEnding(url, "publication_date"),
                    FeedTexts.text(url, "lastmod"));
            Instant published = FeedTexts.timestamp(publishedRaw);
            items.add(FeedTexts.item(
                    loc,
                    loc,
                    baseUrl,
                    descendantEnding(url, "title"),
                    null,
                    imageLoc(url, baseUrl),
                    null,
                    null,
                    published,
                    published));
        }
        return items;
    }

    private static boolean excluded(String absolute, List<String> excludePaths) {
        if (absolute == null || excludePaths == null || excludePaths.isEmpty()) {
            return false;
        }
        String path;
        try {
            path = URI.create(absolute).getPath();
        } catch (IllegalArgumentException ex) {
            return false;
        }
        if (path == null) {
            return false;
        }
        for (String prefix : excludePaths) {
            if (prefix != null && !prefix.isBlank() && path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String first(String a, String b) {
        return a != null ? a : b;
    }

    /** {@code image:loc} under an image element. The article {@code loc} is not a photo. */
    private static String imageLoc(Element url, String baseUrl) {
        for (Element child : url.children()) {
            String name = child.tagName().toLowerCase(Locale.ROOT);
            if (!name.equals("image") && !name.endsWith(":image")) {
                continue;
            }
            String loc = descendantEnding(child, "loc");
            String image = FeedTexts.storyImage(loc, "image");
            if (image != null) {
                return FeedTexts.absolute(image, baseUrl);
            }
        }
        return null;
    }

    /** First descendant whose tag is {@code suffix} or ends with {@code :suffix}, and has no child elements. */
    private static String descendantEnding(Element parent, String suffix) {
        for (Element child : parent.children()) {
            String name = child.tagName().toLowerCase(Locale.ROOT);
            if ((name.equals(suffix) || name.endsWith(":" + suffix)) && child.children().isEmpty()) {
                String value = child.text();
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
            String nested = descendantEnding(child, suffix);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }
}
