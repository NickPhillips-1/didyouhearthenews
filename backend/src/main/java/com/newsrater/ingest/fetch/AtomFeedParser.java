package com.newsrater.ingest.fetch;

import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.RejectCodes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * One Atom document. The item key is {@code atom:id}. {@code rel=next} is not a cursor.
 * Archive paging is the archive URL recorded after the document is applied.
 */
@Component
public class AtomFeedParser {

    public List<PreparedItem> items(byte[] body, String baseUrl) {
        Document doc = HttpsFetchClient.xml(body);
        List<PreparedItem> items = new ArrayList<>();
        for (Element entry : doc.select("entry")) {
            String id = FeedTexts.text(entry, "id");
            if (id == null || id.isBlank()) {
                items.add(new PreparedItem(
                        null, null, FeedTexts.cap(FeedTexts.text(entry, "title"), 4000),
                        null, null, null, null, null, null, RejectCodes.MISSING_IDENTITY));
                continue;
            }
            String link = null;
            for (Element candidate : entry.select("link")) {
                String rel = candidate.attr("rel");
                if (rel.isBlank() || rel.equals("alternate")) {
                    link = candidate.attr("href");
                    break;
                }
            }
            String image = null;
            for (Element candidate : entry.select("link")) {
                if ("enclosure".equals(candidate.attr("rel"))) {
                    image = FeedTexts.storyImage(candidate.attr("href"), candidate.attr("type"));
                    if (image != null) {
                        break;
                    }
                }
            }
            if (image == null) {
                image = FeedTexts.elementImage(entry.selectFirst("content"));
            }
            if (image == null) {
                image = FeedTexts.elementImage(entry.selectFirst("summary"));
            }
            image = FeedTexts.absolute(image, baseUrl);
            Instant published = FeedTexts.timestamp(FeedTexts.text(entry, "published"));
            Instant updated = FeedTexts.timestamp(FeedTexts.text(entry, "updated"));
            Element author = entry.selectFirst("author");
            String byline = author == null ? null : FeedTexts.text(author, "name");
            items.add(FeedTexts.item(
                    id,
                    link,
                    baseUrl,
                    FeedTexts.text(entry, "title"),
                    FeedTexts.text(entry, "summary"),
                    image,
                    byline,
                    FeedTexts.text(entry, "content"),
                    published,
                    updated));
        }
        return items;
    }
}
