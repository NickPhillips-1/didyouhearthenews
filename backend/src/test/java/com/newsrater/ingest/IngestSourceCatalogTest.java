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

/** The configured corpus stores a headline and a feed image URL. Approval matches the operator database. */
class IngestSourceCatalogTest {

    private static final Pattern CODE = Pattern.compile(
            "news-rater\\.ingest\\.sources\\[(\\d+)]\\.code");

    /** Current rows in the operator database, already approved and enabled. */
    private static final Set<String> APPROVED = Set.of(
            "nasa-news-releases",
            "npr-news",
            "publicsource",
            "spotlight-pa",
            "wesa",
            "propublica",
            "the-conversation-us",
            "fox-news",
            "nyt-top-stories",
            "cnn-news");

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
    void storedDatabaseSourcesAreApprovedAndTheRestStayUnapproved() {
        assertThat(indexByCode).hasSize(26);
        assertThat(props.stringPropertyNames()).noneMatch(key -> key.endsWith("grant-expires-at"));
        assertThat(props.stringPropertyNames()).noneMatch(key ->
                key.endsWith("section-feed") && "true".equals(props.getProperty(key)));
        for (String code : indexByCode.keySet()) {
            String prefix = prefix(code);
            String approved = APPROVED.contains(code) ? "true" : "false";
            assertThat(props.getProperty(prefix + ".approved")).as(code).isEqualTo(approved);
            assertThat(props.getProperty(prefix + ".permitted-fields[0]")).as(code).isEqualTo("headline");
            assertThat(props.getProperty(prefix + ".permitted-fields[1]")).as(code).isEqualTo("image_url");
            assertThat(props.getProperty(prefix + ".permitted-fields[2]")).as(code).isNull();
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
                Map.entry("washington-post", "https://feeds.washingtonpost.com/rss/politics"),
                Map.entry("axios", "https://api.axios.com/feed/"),
                Map.entry("politico", "https://rss.politico.com/politics-news.xml"),
                Map.entry("the-hill", "https://thehill.com/homenews/feed/"),
                Map.entry("cbs-news", "https://www.cbsnews.com/latest/rss/politics"),
                Map.entry("nbc-news", "https://feeds.nbcnews.com/nbcnews/public/politics"),
                Map.entry("guardian-us", "https://www.theguardian.com/us-news/rss"),
                Map.entry("washington-examiner", "https://www.washingtonexaminer.com/politics/feed/"),
                Map.entry("new-york-post", "https://nypost.com/politics/feed/"));
        for (var entry : stored.entrySet()) {
            assertThat(props.getProperty(prefix(entry.getKey()) + ".endpoint")).isEqualTo(entry.getValue());
            assertThat(props.getProperty(prefix(entry.getKey()) + ".politics-scope")).isEqualTo("true");
        }
        assertThat(props.getProperty(prefix("cnn-news") + ".politics-path")).isEqualTo("true");
        assertThat(props.getProperty(prefix("cnn-news") + ".kind")).isEqualTo("NEWS_SITEMAP");
        for (String code : indexByCode.keySet()) {
            if (!"cnn-news".equals(code)) {
                assertThat(props.getProperty(prefix(code) + ".politics-path")).as(code).isNotEqualTo("true");
            }
            if (!stored.containsKey(code)) {
                assertThat(props.getProperty(prefix(code) + ".politics-scope")).as(code).isNotEqualTo("true");
            }
        }
        for (String code : new String[] {
                "associated-press", "reuters", "bbc-news", "wall-street-journal",
                "usa-today", "abc-news", "national-review"}) {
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
