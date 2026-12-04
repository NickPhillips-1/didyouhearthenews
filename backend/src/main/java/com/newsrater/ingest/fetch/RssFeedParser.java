package com.newsrater.ingest.fetch;

import com.newsrater.ingest.PreparedItem;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/** One RSS document. The item key is guid, otherwise the absolute link. There is no guid watermark. */
@Component
public class RssFeedParser {

    public List<PreparedItem> items(byte[] body, String baseUrl) {
        Document doc = HttpsFetchClient.xml(body);
        List<PreparedItem> items = new ArrayList<>();
        for (Element item : doc.select("item")) {
            String link = FeedTexts.text(item, "link");
            if (link == null) {
                Element linkEl = item.selectFirst("link");
                link = linkEl == null ? null : linkEl.attr("href");
            }
            String image = itemImage(item, baseUrl);
            String encoded = FeedTexts.childEnding(item, "encoded");
            Instant published = FeedTexts.timestamp(FeedTexts.text(item, "pubDate"));
            items.add(FeedTexts.item(
                    FeedTexts.text(item, "guid"),
                    link,
                    baseUrl,
                    FeedTexts.text(item, "title"),
                    FeedTexts.text(item, "description"),
                    image,
                    first(FeedTexts.text(item, "author"), FeedTexts.childEnding(item, "creator")),
                    encoded,
                    published,
                    published));
        }
        return items;
    }

    private static String first(String a, String b) {
        return a != null ? a : b;
    }

    /**
     * Feed media first, then an image enclosure, then a photo inside the HTML.
     * Audio enclosures and tracking pixels are skipped.
     */
    private static String itemImage(Element item, String baseUrl) {
        String image = imageAttr(item, "content");
        if (image == null) {
            image = imageAttr(item, "thumbnail");
        }
        if (image == null) {
            Element enclosure = item.selectFirst("enclosure");
            if (enclosure != null) {
                image = FeedTexts.storyImage(enclosure.attr("url"), enclosure.attr("type"));
            }
        }
        if (image == null) {
            image = FeedTexts.elementImage(item.selectFirst("description"));
        }
        if (image == null) {
            image = FeedTexts.elementImage(childEndingElement(item, "encoded"));
        }
        return FeedTexts.absolute(image, baseUrl);
    }

    private static String imageAttr(Element parent, String suffix) {
        for (Element child : parent.children()) {
            String name = child.tagName().toLowerCase(java.util.Locale.ROOT);
            if (!name.equals(suffix) && !name.endsWith(":" + suffix)) {
                continue;
            }
            String type = child.attr("type");
            if (type == null || type.isBlank()) {
                type = child.attr("medium");
            }
            String image = FeedTexts.storyImage(child.attr("url"), type);
            if (image != null) {
                return image;
            }
        }
        return null;
    }

    private static Element childEndingElement(Element parent, String suffix) {
        for (Element child : parent.children()) {
            String name = child.tagName().toLowerCase(java.util.Locale.ROOT);
            if (name.equals(suffix) || name.endsWith(":" + suffix)) {
                return child;
            }
        }
        return null;
    }
}
