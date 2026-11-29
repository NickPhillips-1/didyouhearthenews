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
            String image = null;
            Element enclosure = item.selectFirst("enclosure");
            if (enclosure != null && !enclosure.attr("url").isBlank()) {
                image = enclosure.attr("url");
            }
            if (image == null) {
                image = attrEnding(item, "content", "url");
            }
            if (image == null) {
                image = attrEnding(item, "thumbnail", "url");
            }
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

    private static String attrEnding(Element parent, String suffix, String attr) {
        for (Element child : parent.children()) {
            String name = child.tagName().toLowerCase(java.util.Locale.ROOT);
            if (name.equals(suffix) || name.endsWith(":" + suffix)) {
                String value = child.attr(attr);
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
        }
        return null;
    }
}
