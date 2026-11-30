package com.newsrater.ingest.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.RejectCodes;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedParserTest {

    @Test
    void rssUsesGuidThenLinkAndRejectsAMissingIdentity() {
        byte[] body = """
                <rss><channel>
                  <item>
                    <guid>guid-1</guid>
                    <link>https://example.com/from-link</link>
                    <title>Guid wins</title>
                    <pubDate>Sat, 01 Jun 2024 12:00:00 GMT</pubDate>
                  </item>
                  <item>
                    <link>https://example.com/only-link</link>
                    <title>Link is the key</title>
                  </item>
                  <item><title>No identity</title></item>
                </channel></rss>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new RssFeedParser().items(body, "https://example.com/feed");
        assertThat(items).extracting(PreparedItem::dedupKey)
                .containsExactly("guid-1", "https://example.com/only-link", null);
        assertThat(items.get(2).rejectCode()).isEqualTo(RejectCodes.MISSING_IDENTITY);
    }

    @Test
    void atomRequiresAnIdAndDoesNotUseRelNextAsAnItem() {
        byte[] body = """
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <link rel="next" href="https://example.com/feed?page=2"/>
                  <entry>
                    <id>tag:example.com,2024:1</id>
                    <title>Live entry</title>
                    <updated>2024-06-01T12:00:00Z</updated>
                    <link rel="alternate" href="https://example.com/a"/>
                  </entry>
                  <entry><title>Missing id</title><link href="https://example.com/b"/></entry>
                </feed>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new AtomFeedParser().items(body, "https://example.com/feed");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).dedupKey()).isEqualTo("tag:example.com,2024:1");
        assertThat(items).extracting(PreparedItem::dedupKey).doesNotContain("https://example.com/feed?page=2");
        assertThat(items.get(1).rejectCode()).isEqualTo(RejectCodes.MISSING_IDENTITY);
    }

    @Test
    void newsSitemapUsesLocAndTitleAndDropsAnExcludedPath() {
        byte[] body = """
                <?xml version="1.0" encoding="UTF-8"?>
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
                        xmlns:news="http://www.google.com/schemas/sitemap-news/0.9">
                  <url>
                    <loc>https://www.cnn.com/2026/11/30/politics/example</loc>
                    <lastmod>2026-11-30T17:11:38.850000+00:00</lastmod>
                    <news:news>
                      <news:publication_date>2026-11-30T17:11:00.000Z</news:publication_date>
                      <news:title>Example headline</news:title>
                    </news:news>
                  </url>
                  <url>
                    <loc>https://www.cnn.com/cnn-underscored/deals/mattress</loc>
                    <news:news>
                      <news:publication_date>2026-11-30T17:11:00.000Z</news:publication_date>
                      <news:title>Mattress deals</news:title>
                    </news:news>
                  </url>
                  <url><news:title>No loc</news:title></url>
                </urlset>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new NewsSitemapParser().items(
                body, "https://www.cnn.com/sitemap/news.xml", List.of("/cnn-underscored/"));
        assertThat(items).hasSize(2);
        assertThat(items.get(0).dedupKey()).isEqualTo("https://www.cnn.com/2026/11/30/politics/example");
        assertThat(items.get(0).canonicalUrl()).isEqualTo("https://www.cnn.com/2026/11/30/politics/example");
        assertThat(items.get(0).headline()).isEqualTo("Example headline");
        assertThat(items.get(0).publishedAt()).isEqualTo(Instant.parse("2026-11-30T17:11:00.000Z"));
        assertThat(items.get(1).rejectCode()).isEqualTo(RejectCodes.MISSING_IDENTITY);
    }
}
