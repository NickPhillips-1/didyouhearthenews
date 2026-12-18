package com.newsrater.ingest.fetch;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Autowired;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Component;

/**
 * HTTPS ingest fetch. Private, loopback, link-local, and metadata addresses are refused
 * on every resolved hop. XML is parsed with DTD and entity expansion off.
 */
@Component
public class HttpsFetchClient {

    public static final int MAX_BYTES = 2_000_000;
    public static final int MAX_HOPS = 5;
    public static final String USER_AGENT = "DidYouHearTheNews/1.0";

    private final DnsLookup dns;
    private final HttpTransport transport;

    @Autowired
    public HttpsFetchClient() {
        this(HttpsFetchClient::systemLookup, new JdkTransport());
    }

    public HttpsFetchClient(DnsLookup dns, HttpTransport transport) {
        this.dns = dns;
        this.transport = transport;
    }

    public FetchResponse get(String url, String etag, String lastModified) {
        return get(url, etag, lastModified, Map.of(), MAX_HOPS);
    }

    public FetchResponse get(String url, String etag, String lastModified, Map<String, String> headers) {
        return get(url, etag, lastModified, headers, MAX_HOPS);
    }

    private FetchResponse get(String url, String etag, String lastModified, Map<String, String> headers, int hopsLeft) {
        if (hopsLeft <= 0) {
            throw new IngestFetchException("hop-cap");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IngestFetchException("broken-url");
        }
        if (uri.getScheme() == null || !uri.getScheme().equalsIgnoreCase("https") || uri.getHost() == null) {
            throw new IngestFetchException("https-only");
        }
        if (blockedHost(uri.getHost())) {
            throw new IngestFetchException("blocked-host");
        }
        try {
            for (InetAddress address : dns.lookup(uri.getHost())) {
                if (forbidden(address)) {
                    throw new IngestFetchException("private-address");
                }
            }
            TransportResult result = transport.exchange(uri, etag, lastModified, headers);
            if (result.status() == 301 || result.status() == 302 || result.status() == 303
                    || result.status() == 307 || result.status() == 308) {
                if (result.location() == null || result.location().isBlank()) {
                    throw new IngestFetchException("redirect");
                }
                URI next = uri.resolve(result.location());
                return get(next.toString(), etag, lastModified, headers, hopsLeft - 1);
            }
            byte[] body = result.body() == null ? new byte[0] : result.body();
            if (body.length > MAX_BYTES) {
                throw new IngestFetchException("body-cap");
            }
            return new FetchResponse(
                    result.status(), body, result.etag(), result.lastModified(), uri.toString(), result.retryAfter());
        } catch (IngestFetchException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestFetchException("fetch-failed");
        } catch (HttpConnectTimeoutException e) {
            throw new IngestFetchException("connect-timeout");
        } catch (HttpTimeoutException e) {
            throw new IngestFetchException("timeout");
        } catch (IOException e) {
            throw new IngestFetchException("fetch-failed");
        }
    }

    /**
     * Refuse a document type declaration before the root element.
     * Jsoup does not expand external entities. A doctype quoted inside an item is not that declaration.
     */
    public static Document xml(byte[] body) {
        String text = new String(body, StandardCharsets.UTF_8);
        String leading = leadingMarkup(text).toLowerCase(Locale.ROOT);
        if (leading.startsWith("<!doctype") || leading.startsWith("<!entity")) {
            throw new IngestFetchException("dtd-refused");
        }
        return Jsoup.parse(text, "", Parser.xmlParser());
    }

    /** Markup after the XML declaration and comments. A parser-honored doctype is this prefix. */
    static String leadingMarkup(String text) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            while (i < n && Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            if (i + 1 < n && text.charAt(i) == '<' && text.charAt(i + 1) == '?') {
                int end = text.indexOf("?>", i);
                if (end < 0) {
                    return text.substring(i);
                }
                i = end + 2;
                continue;
            }
            if (i + 3 < n && text.regionMatches(true, i, "<!--", 0, 4)) {
                int end = text.indexOf("-->", i);
                if (end < 0) {
                    return text.substring(i);
                }
                i = end + 3;
                continue;
            }
            break;
        }
        return i >= n ? "" : text.substring(i);
    }

    static boolean blockedHost(String host) {
        String name = host.toLowerCase(Locale.ROOT);
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        return name.equals("localhost")
                || name.endsWith(".localhost")
                || name.equals("metadata.google.internal")
                || name.endsWith(".metadata.google.internal")
                || name.equals("metadata.internal");
    }

    static boolean forbidden(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int a = bytes[0] & 0xff;
            int b = bytes[1] & 0xff;
            if (a == 0 || a == 255) {
                return true;
            }
            if (a == 100 && b >= 64 && b <= 127) {
                return true;
            }
            if (a == 169 && b == 254) {
                return true;
            }
            if (a >= 240) {
                return true;
            }
        } else if (bytes.length == 16) {
            int first = bytes[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {
                return true;
            }
        }
        return false;
    }

    private static List<InetAddress> systemLookup(String host) throws IOException {
        return List.of(InetAddress.getAllByName(host));
    }

    @FunctionalInterface
    public interface DnsLookup {
        List<InetAddress> lookup(String host) throws IOException;
    }

    public interface HttpTransport {
        TransportResult exchange(URI uri, String etag, String lastModified, Map<String, String> headers)
                throws IOException, InterruptedException;
    }

    public record TransportResult(
            int status, byte[] body, String etag, String lastModified, String location, String retryAfter) {

        public TransportResult(int status, byte[] body, String etag, String lastModified, String location) {
            this(status, body, etag, lastModified, location, null);
        }
    }

    static final class JdkTransport implements HttpTransport {
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        @Override
        public TransportResult exchange(URI uri, String etag, String lastModified, Map<String, String> headers)
                throws IOException, InterruptedException {
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
                    .GET();
            if (etag != null && !etag.isBlank()) {
                builder.header("If-None-Match", etag);
            }
            if (lastModified != null && !lastModified.isBlank()) {
                builder.header("If-Modified-Since", lastModified);
            }
            headers.forEach(builder::header);
            HttpResponse<InputStream> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            byte[] body;
            try (InputStream in = response.body()) {
                body = in.readNBytes(MAX_BYTES + 1);
            }
            return new TransportResult(
                    response.statusCode(),
                    body,
                    response.headers().firstValue("etag").orElse(null),
                    response.headers().firstValue("last-modified").orElse(null),
                    response.headers().firstValue("location").orElse(null),
                    response.headers().firstValue("retry-after").orElse(null));
        }
    }
}
