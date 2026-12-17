package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The configured corpus stores a headline and a feed image URL. A stored national desk is approved. */
class IngestSourceCatalogTest {

    private static final Pattern CODE = Pattern.compile(
            "news-rater\\.ingest\\.sources\\[(\\d+)]\\.code");

    /** No document was stored, so these stay unfetched. */
    private static final Set<String> UNAPPROVED = Set.of(
            "associated-press",
            "reuters",
            "wall-street-journal",
            "usa-today",
            "national-review");

    /** Politics desks. A general or US-news feed stays on the signal list. */
    private static final Set<String> SECTION_FEEDS = Set.of(
            "fox-news",
            "washington-post",
            "politico",
            "the-hill",
            "cbs-news",
            "nbc-news",
            "washington-examiner",
            "new-york-post",
            "abc-news",
            "pbs-newshour",
            "huffpost",
            "vox",
            "time",
            "breitbart",
            "washington-times",
            "roll-call",
            "newsnation",
            "the-atlantic",
            "cnbc",
            "daily-wire",
            "mother-jones",
            "slate",
            "nyt-news-sitemap",
            "fox-news-sitemap",
            "nypost-news-sitemap",
            "hill-news-sitemap",
            "axios-news-sitemap",
            "examiner-news-sitemap",
            "nbc-news-sitemap",
            "time-news-sitemap",
            "cnbc-news-sitemap");

    /** Endpoints that are not the U.S. politics corpus. */
    private static final Set<String> OUTSIDE_POLITICS = Set.of(
            "nasa-news-releases",
            "publicsource",
            "spotlight-pa",
            "wesa",
            "the-conversation-us");

    private static Properties props;
    private static Map<String, String> indexByCode;

    @BeforeAll
    static void load() throws IOException {
        props = new Properties();
        try (InputStream in = IngestSourceCatalogTest.class.getResourceAsStream("/application.properties")) {
            assertThat(in).isNotNull();
            props.load(in);
        }
        indexByCode = new HashMap<>();
        for (String key : props.stringPropertyNames()) {
            Matcher matcher = CODE.matcher(key);
            if (matcher.matches()) {
                indexByCode.put(props.getProperty(key), matcher.group(1));
            }
        }
    }

    @Test
    void storedNationalDesksAreApprovedAndBlockedSourcesStayUnapproved() {
        assertThat(indexByCode).hasSize(51);
        assertThat(props.stringPropertyNames()).noneMatch(key -> key.endsWith("grant-expires-at"));
        for (String code : indexByCode.keySet()) {
            String prefix = prefix(code);
            String approved = UNAPPROVED.contains(code) ? "false" : "true";
            assertThat(props.getProperty(prefix + ".approved")).as(code).isEqualTo(approved);
            assertThat(props.getProperty(prefix + ".permitted-fields[0]")).as(code).isEqualTo("headline");
            assertThat(props.getProperty(prefix + ".permitted-fields[1]")).as(code).isEqualTo("image_url");
            assertThat(props.getProperty(prefix + ".permitted-fields[2]")).as(code).isNull();
            String section = props.getProperty(prefix + ".section-feed");
            if (SECTION_FEEDS.contains(code)) {
                assertThat(section).as(code).isEqualTo("true");
            } else {
                assertThat(section).as(code).isNotEqualTo("true");
            }
        }
        assertThat(props.stringPropertyNames())
                .filteredOn(key -> key.contains(".domains["))
                .noneMatch(key -> "go.com".equals(props.getProperty(key)));
        assertThat(props.getProperty(prefix("abc-news") + ".domains[0]")).isEqualTo("abcnews.go.com");
    }

    @Test
    void politicsScopeIsOnOnlyForStoredNationalFeeds() {
        Map<String, String> stored = Map.ofEntries(
                Map.entry("npr-news", "https://feeds.npr.org/1014/rss.xml"),
                Map.entry("propublica", "https://www.propublica.org/feeds/propublica/main"),
                Map.entry("fox-news", "https://feeds.foxnews.com/foxnews/politics"),
                Map.entry("nyt-top-stories", "https://rss.nytimes.com/services/xml/rss/nyt/Politics.xml"),
                Map.entry("cnn-news", "https://www.cnn.com/sitemap/news.xml"),
                Map.entry("bbc-news", "https://feeds.bbci.co.uk/news/world/us_and_canada/rss.xml"),
                Map.entry("washington-post", "https://feeds.washingtonpost.com/rss/politics"),
                Map.entry("axios", "https://api.axios.com/feed/"),
                Map.entry("abc-news", "https://abcnews.go.com/abcnews/politicsheadlines"),
                Map.entry("politico", "https://rss.politico.com/politics-news.xml"),
                Map.entry("the-hill", "https://thehill.com/homenews/feed/"),
                Map.entry("cbs-news", "https://www.cbsnews.com/latest/rss/politics"),
                Map.entry("nbc-news", "https://feeds.nbcnews.com/nbcnews/public/politics"),
                Map.entry("guardian-us", "https://www.theguardian.com/us-news/rss"),
                Map.entry("washington-examiner", "https://www.washingtonexaminer.com/politics/feed/"),
                Map.entry("new-york-post", "https://nypost.com/politics/feed/"),
                Map.entry("pbs-newshour", "https://www.pbs.org/newshour/feeds/rss/politics"),
                Map.entry("huffpost", "https://www.huffpost.com/section/politics/feed"),
                Map.entry("vox", "https://www.vox.com/rss/politics/index.xml"),
                Map.entry("time", "https://time.com/politics/feed/"),
                Map.entry("breitbart", "https://www.breitbart.com/politics/feed/"),
                Map.entry("washington-times", "https://www.washingtontimes.com/rss/headlines/news/politics/"),
                Map.entry("roll-call", "https://rollcall.com/feed/"),
                Map.entry("newsnation", "https://www.newsnationnow.com/politics/feed/"),
                Map.entry("the-atlantic", "https://www.theatlantic.com/feed/channel/politics/"),
                Map.entry("cnbc", "https://www.cnbc.com/id/10000113/device/rss/rss.html"),
                Map.entry("daily-wire", "https://www.dailywire.com/feeds/rss.xml"),
                Map.entry("mother-jones", "https://www.motherjones.com/politics/feed/"),
                Map.entry("slate", "https://slate.com/feeds/news-and-politics.rss"),
                Map.entry("los-angeles-times", "https://www.latimes.com/politics/rss2.0.xml"),
                Map.entry("al-jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
                Map.entry("daily-beast", "https://www.thedailybeast.com/arc/outboundfeeds/rss/?outputType=xml"),
                Map.entry("nyt-news-sitemap", "https://www.nytimes.com/sitemaps/new/news.xml.gz"),
                Map.entry("fox-news-sitemap", "https://www.foxnews.com/sitemap.xml?type=news"),
                Map.entry("nypost-news-sitemap", "https://nypost.com/news-sitemap.xml"),
                Map.entry("hill-news-sitemap", "https://thehill.com/news-sitemap.xml"),
                Map.entry("axios-news-sitemap", "https://www.axios.com/sitemaps/news.xml"),
                Map.entry("examiner-news-sitemap", "https://www.washingtonexaminer.com/news-sitemap.xml"),
                Map.entry("nbc-news-sitemap", "https://www.nbcnews.com/sitemap/nbcnews/sitemap-news"),
                Map.entry("time-news-sitemap", "https://time.com/news-sitemap.xml"),
                Map.entry("cnbc-news-sitemap", "https://www.cnbc.com/sitemap_news.xml"));
        for (var entry : stored.entrySet()) {
            assertThat(props.getProperty(prefix(entry.getKey()) + ".endpoint")).isEqualTo(entry.getValue());
            assertThat(props.getProperty(prefix(entry.getKey()) + ".politics-scope")).isEqualTo("true");
        }
        assertThat(props.getProperty(prefix("cnn-news") + ".politics-path")).isEqualTo("true");
        assertThat(props.getProperty(prefix("cnn-news") + ".kind")).isEqualTo("NEWS_SITEMAP");
        for (String code : new String[] {"vox", "the-atlantic", "cnbc", "the-conversation-us"}) {
            assertThat(props.getProperty(prefix(code) + ".kind")).as(code).isEqualTo("ATOM");
        }
        for (String code : indexByCode.keySet()) {
            if (!"cnn-news".equals(code)) {
                assertThat(props.getProperty(prefix(code) + ".politics-path")).as(code).isNotEqualTo("true");
            }
            if (!stored.containsKey(code)) {
                assertThat(props.getProperty(prefix(code) + ".politics-scope")).as(code).isNotEqualTo("true");
                assertThat(OUTSIDE_POLITICS.contains(code) || UNAPPROVED.contains(code)).as(code).isTrue();
            }
        }
        for (String code : UNAPPROVED) {
            assertThat(props.getProperty(prefix(code) + ".endpoint")).as(code).isNull();
        }
        assertThat(props.getProperty(prefix("nasa-news-releases") + ".endpoint"))
                .isEqualTo("https://www.nasa.gov/news-release/feed/");
        assertThat(props.getProperty(prefix("publicsource") + ".endpoint"))
                .isEqualTo("https://www.publicsource.org/feed/");
        assertThat(props.getProperty(prefix("spotlight-pa") + ".endpoint"))
                .isEqualTo("https://www.spotlightpa.org/feeds/full.xml");
        assertThat(props.getProperty(prefix("wesa") + ".endpoint"))
                .isEqualTo("https://www.wesanews.org/index.rss");
        assertThat(props.getProperty(prefix("the-conversation-us") + ".endpoint"))
                .isEqualTo("https://theconversation.com/us/articles.atom");
    }

    private static String prefix(String code) {
        return "news-rater.ingest.sources[" + indexByCode.get(code) + "]";
    }
}
