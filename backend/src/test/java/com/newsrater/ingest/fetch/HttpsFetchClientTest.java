package com.newsrater.ingest.fetch;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.fetch.HttpsFetchClient.TransportResult;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class HttpsFetchClientTest {

    @Test
    void nonHttpsPrivateAndRedirectToPrivateAreRefused() throws Exception {
        HttpsFetchClient client = new HttpsFetchClient(
                host -> List.of(InetAddress.getByName(host.equals("news.example") ? "8.8.8.8" : host)),
                (uri, etag, modified, headers) -> new TransportResult(
                        302, new byte[0], null, null, "https://10.1.2.3/secret"));
        assertThatThrownBy(() -> client.get("http://news.example/feed", null, null))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("https-only");
        HttpsFetchClient privateClient = new HttpsFetchClient(
                host -> List.of(InetAddress.getByName("10.1.2.3")),
                (uri, etag, modified, headers) -> new TransportResult(200, new byte[0], null, null, null));
        assertThatThrownBy(() -> privateClient.get("https://news.example/feed", null, null))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("private-address");
        assertThatThrownBy(() -> client.get("https://news.example/feed", null, null))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("private-address");
        assertThatThrownBy(() -> client.get("https://metadata.google.internal/computeMetadata", null, null))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("blocked-host");
    }

    @Test
    void xmlRefusesADoctype() {
        byte[] body = "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><rss></rss>"
                .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> HttpsFetchClient.xml(body))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("dtd-refused");
    }

    @Test
    void redirectHopsAreCapped() {
        AtomicInteger hops = new AtomicInteger();
        HttpsFetchClient client = new HttpsFetchClient(
                host -> List.of(InetAddress.getByName("8.8.8.8")),
                (uri, etag, modified, headers) -> {
                    hops.incrementAndGet();
                    return new TransportResult(302, new byte[0], null, null, "https://news.example/again");
                });
        assertThatThrownBy(() -> client.get("https://news.example/feed", null, null))
                .isInstanceOf(IngestFetchException.class)
                .hasMessage("hop-cap");
        assertThat(hops.get()).isLessThanOrEqualTo(HttpsFetchClient.MAX_HOPS);
    }

    private static void assertThat(int value) {
        org.assertj.core.api.Assertions.assertThat(value).isLessThanOrEqualTo(HttpsFetchClient.MAX_HOPS);
    }
}
