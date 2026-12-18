package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.cluster.ClusterStore;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Audit (f): a quiet stream sent no status line, no event names the page listened to, and no heartbeat.
 * This opens the real HTTP stream the browser opens.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:management-stream;DB_CLOSE_DELAY=-1",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.monitoring=false",
        "news-rater.management.heartbeat=PT1S",
        "news-rater.admin.emails=stream-admin@example.test"
})
class ManagementEventsStreamTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ClusterStore clusters;

    @Autowired
    private TransactionTemplate transactions;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Test
    void streamSendsReadyAtOnceThenNamedChangesAndHeartbeats() throws Exception {
        String cookie = signIn();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/management/events"))
                .header("Cookie", cookie)
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        CompletableFuture<HttpResponse<InputStream>> pending =
                http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        HttpResponse<InputStream> response = pending.get(3, TimeUnit.SECONDS);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("content-type").orElse("")).startsWith("text/event-stream");

        LinkedBlockingQueue<String> lines = new LinkedBlockingQueue<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    lines.add(line);
                }
            } catch (Exception ignored) {
                // The test closes the stream.
            }
        });
        reader.setDaemon(true);
        reader.start();

        assertThat(until(lines, "event:ready", 3)).as("ready event").isTrue();

        transactions.executeWithoutResult(status -> clusters.audit("CREATE", null, null, "cluster", "stream test"));
        List<String> seen = new ArrayList<>();
        assertThat(until(lines, "event:change", 3, seen)).as("change event").isTrue();
        String data = next(lines, "data:", 3);
        assertThat(data).contains("\"type\":\"STORY_STARTED\"").contains("\"category\":\"GROUPING\"");

        assertThat(until(lines, ":", 3)).as("heartbeat comment").isTrue();
        response.body().close();
    }

    private String signIn() throws Exception {
        HttpRequest signup = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/account/signup"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"stream-admin@example.test\",\"password\":\"" + ManagementFixtures.PASSWORD + "\"}"))
                .build();
        HttpResponse<String> created = http.send(signup, HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        String setCookie = created.headers().firstValue("set-cookie").orElseThrow();
        return setCookie.split(";", 2)[0];
    }

    private static boolean until(LinkedBlockingQueue<String> lines, String prefix, int seconds) throws Exception {
        return until(lines, prefix, seconds, new ArrayList<>());
    }

    private static boolean until(LinkedBlockingQueue<String> lines, String prefix, int seconds, List<String> seen)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < deadline) {
            String line = lines.poll(100, TimeUnit.MILLISECONDS);
            if (line == null) {
                continue;
            }
            seen.add(line);
            if (line.replace(" ", "").startsWith(prefix.replace(" ", ""))) {
                return true;
            }
        }
        return false;
    }

    private static String next(LinkedBlockingQueue<String> lines, String prefix, int seconds) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < deadline) {
            String line = lines.poll(100, TimeUnit.MILLISECONDS);
            if (line != null && line.startsWith(prefix)) {
                return line;
            }
        }
        return "";
    }
}
