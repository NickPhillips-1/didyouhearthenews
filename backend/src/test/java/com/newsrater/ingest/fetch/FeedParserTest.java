package com.newsrater.ingest.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.HeadlineText;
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
                        xmlns:news="http://www.google.com/schemas/sitemap-news/0.9"
                        xmlns:image="http://www.google.com/schemas/sitemap-image/1.1">
                  <url>
                    <loc>https://www.cnn.com/2026/11/30/politics/example</loc>
                    <lastmod>2026-11-30T17:11:38.850000+00:00</lastmod>
                    <news:news>
                      <news:publication_date>2026-11-30T17:11:00.000Z</news:publication_date>
                      <news:title>Example headline</news:title>
                    </news:news>
                    <image:image>
                      <image:loc>https://media.example/schumer.jpg</image:loc>
                    </image:image>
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
        assertThat(items.get(0).imageUrl()).isEqualTo("https://media.example/schumer.jpg");
        assertThat(items.get(1).rejectCode()).isEqualTo(RejectCodes.MISSING_IDENTITY);
    }

    @Test
    void rssPrefersMediaAndSkipsAudioAndTrackingPixels() {
        byte[] body = """
                <rss><channel>
                  <item>
                    <guid>media</guid>
                    <link>https://example.com/media</link>
                    <title>Media photo</title>
                    <enclosure url="https://cdn.example/audio.mp3" type="audio/mpeg"/>
                    <media:content url="https://cdn.example/media.jpg" type="image/jpeg"/>
                    <description><![CDATA[<img src="https://cdn.example/other.jpg"/>]]></description>
                  </item>
                  <item>
                    <guid>html</guid>
                    <link>https://example.com/html</link>
                    <title>HTML photo</title>
                    <description><![CDATA[
                      <img src="https://media.npr.org/include/images/tracking/npr-rss-pixel.png"/>
                      <img src="https://cdn.example/story.jpg"/>
                    ]]></description>
                  </item>
                  <item>
                    <guid>audio</guid>
                    <link>https://example.com/audio</link>
                    <title>Audio only</title>
                    <enclosure url="https://cdn.example/only.mp3" type="audio/mpeg"/>
                  </item>
                </channel></rss>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new RssFeedParser().items(body, "https://example.com/feed");
        assertThat(items).extracting(PreparedItem::imageUrl)
                .containsExactly(
                        "https://cdn.example/media.jpg",
                        "https://cdn.example/story.jpg",
                        null);
    }

    @Test
    void plainTurnsANumericApostropheIntoAnApostrophe() {
        assertThat(HeadlineText.plain("The business of being America&#039;s ally"))
                .isEqualTo("The business of being America's ally");
        assertThat(HeadlineText.plain("The business of being America&amp;#039;s ally"))
                .isEqualTo("The business of being America's ally");
        assertThat(HeadlineText.plain("America's ally")).isEqualTo("America's ally");
        assertThat(HeadlineText.plain("AT&T wins")).isEqualTo("AT&T wins");
        assertThat(HeadlineText.plain(null)).isNull();
    }

    @Test
    void newsSitemapDecodesADoubleEscapedApostrophe() {
        byte[] body = """
                <?xml version="1.0" encoding="UTF-8"?>
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
                        xmlns:news="http://www.google.com/schemas/sitemap-news/0.9">
                  <url>
                    <loc>https://www.washingtonexaminer.com/politics/ally</loc>
                    <news:news>
                      <news:publication_date>2026-12-10T15:00:00Z</news:publication_date>
                      <news:title>The business of being America&amp;#039;s ally</news:title>
                    </news:news>
                  </url>
                </urlset>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new NewsSitemapParser().items(
                body, "https://www.washingtonexaminer.com/news-sitemap.xml", List.of());
        assertThat(items).extracting(PreparedItem::headline)
                .containsExactly("The business of being America's ally");
    }

    @Test
    void rssDecodesAnApostropheLeftInCharacterData() {
        byte[] body = """
                <rss><channel>
                  <item>
                    <guid>ally</guid>
                    <link>https://www.washingtonexaminer.com/politics/ally</link>
                    <title><![CDATA[The business of being America&#039;s ally]]></title>
                  </item>
                </channel></rss>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new RssFeedParser().items(body, "https://www.washingtonexaminer.com/feed");
        assertThat(items).extracting(PreparedItem::headline)
                .containsExactly("The business of being America's ally");
    }

    @Test
    void atomReadsAPhotoFromContentHtml() {
        byte[] body = """
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <entry>
                    <id>tag:example.com,2024:1</id>
                    <title>With photo</title>
                    <updated>2024-06-01T12:00:00Z</updated>
                    <link rel="alternate" href="https://example.com/a"/>
                    <link rel="enclosure" type="audio/mpeg" href="https://cdn.example/a.mp3"/>
                    <content type="html">&lt;img src="https://cdn.example/atom.jpg" /&gt;</content>
                  </entry>
                </feed>
                """.getBytes(StandardCharsets.UTF_8);
        List<PreparedItem> items = new AtomFeedParser().items(body, "https://example.com/feed");
        assertThat(items).extracting(PreparedItem::imageUrl)
                .containsExactly("https://cdn.example/atom.jpg");
    }
}
