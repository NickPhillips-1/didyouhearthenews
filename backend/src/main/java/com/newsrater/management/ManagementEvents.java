package com.newsrater.management;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.newsrater.cluster.ClusterNoted;
import com.newsrater.dto.ManagementLiveEventDto;
import com.newsrater.ingest.IngestRunClosed;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The Management live stream. A new stream gets {@code ready} at once, so the browser sees the response
 * headers even on a quiet system; a comment every heartbeat keeps proxies from closing it; committed
 * changes arrive as {@code change} events whose data is a {@link ManagementLiveEventDto}. Listeners only
 * queue an event. A single sender thread writes to the browsers, so a slow browser never holds up
 * collection or grouping, and a browser that falls more than {@value #MAX_QUEUED} events behind loses
 * the oldest ones.
 */
@Component
public class ManagementEvents {

    static final int MAX_QUEUED = 100;

    private static final Logger log = LoggerFactory.getLogger(ManagementEvents.class);

    private final CopyOnWriteArrayList<Client> clients = new CopyOnWriteArrayList<>();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "management-events");
        thread.setDaemon(true);
        return thread;
    });
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private volatile Instant lastSent;
    private volatile Instant lastFailed;

    public ManagementEvents(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public SseEmitter open(String lastEventId) {
        SseEmitter emitter = new SseEmitter(0L);
        Client client = new Client(emitter);
        clients.add(client);
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onTimeout(() -> clients.remove(client));
        emitter.onError(error -> clients.remove(client));
        try {
            emitter.send(SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON).reconnectTime(2000));
            for (ManagementLiveEventDto missed : missedSince(lastEventId)) {
                emitter.send(change(missed));
            }
        } catch (IOException | IllegalStateException ex) {
            clients.remove(client);
            emitter.completeWithError(ex);
        }
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNoted(ClusterNoted noted) {
        String type = ActivityTypes.type(noted.action(), noted.actor());
        if (type == null || clients.isEmpty()) {
            return;
        }
        String category = ActivityTypes.category(type, "cluster".equals(noted.actor()));
        Instant at = Instant.now();
        broadcast(() -> new ManagementLiveEventDto(noted.auditKey(), type, category, Rates.iso(at),
                storyRef(noted.eventKey()), noted.articleKey(), null));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRunClosed(IngestRunClosed closed) {
        String type = "FAILED".equals(closed.status()) ? "COLLECTION_FAILED"
                : closed.newArticles() > 0 ? "ARTICLES_COLLECTED" : null;
        if (type == null || clients.isEmpty()) {
            return;
        }
        broadcast(() -> new ManagementLiveEventDto(0L, type, ActivityTypes.category(type, true),
                Rates.iso(closed.closedAt()), null, null, publisherOf(closed.sourceCode())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChanged(ManagementChanged changed) {
        if (clients.isEmpty()) {
            return;
        }
        Instant at = Instant.now();
        broadcast(() -> new ManagementLiveEventDto(0L, changed.type(), changed.category(), Rates.iso(at),
                changed.storyRef(), changed.articleId(), changed.sourceCode()));
    }

    @Scheduled(fixedDelayString = "${news-rater.management.heartbeat:PT15S}",
            initialDelayString = "${news-rater.management.heartbeat:PT15S}")
    public void heartbeat() {
        for (Client client : clients) {
            client.offer(Frame.HEARTBEAT);
            schedule(client);
        }
    }

    /** Open streams, events sent, sends that failed, and when each last happened. */
    public Stats stats() {
        return new Stats(clients.size(), sent.get(), failed.get(), lastSent, lastFailed);
    }

    @PreDestroy
    void stop() {
        sender.shutdownNow();
        for (Client client : clients) {
            client.emitter.complete();
        }
        clients.clear();
    }

    private void broadcast(java.util.function.Supplier<ManagementLiveEventDto> event) {
        sender.execute(() -> {
            ManagementLiveEventDto built;
            try {
                built = event.get();
            } catch (RuntimeException ex) {
                log.debug("management.events.build.fail code={}", ex.getClass().getSimpleName());
                return;
            }
            Frame frame = new Frame(built);
            for (Client client : clients) {
                client.offer(frame);
                drain(client);
            }
        });
    }

    private void schedule(Client client) {
        if (client.scheduled.compareAndSet(false, true)) {
            sender.execute(() -> {
                client.scheduled.set(false);
                drain(client);
            });
        }
    }

    private void drain(Client client) {
        Frame next;
        while ((next = client.poll()) != null) {
            try {
                client.emitter.send(next.event() == null ? SseEmitter.event().comment("keep-alive") : change(next.event()));
                sent.incrementAndGet();
                lastSent = Instant.now();
            } catch (IOException | IllegalStateException ex) {
                failed.incrementAndGet();
                lastFailed = Instant.now();
                clients.remove(client);
                client.emitter.completeWithError(ex);
                return;
            }
        }
    }

    private SseEmitter.SseEventBuilder change(ManagementLiveEventDto event) {
        SseEmitter.SseEventBuilder frame = SseEmitter.event().name("change");
        if (event.seq() > 0) {
            frame.id(Long.toString(event.seq()));
        }
        try {
            return frame.data(json.writeValueAsString(event), MediaType.APPLICATION_JSON);
        } catch (JsonProcessingException ex) {
            return frame.data("{}", MediaType.APPLICATION_JSON);
        }
    }

    private List<ManagementLiveEventDto> missedSince(String lastEventId) {
        long after;
        try {
            after = lastEventId == null || lastEventId.isBlank() ? 0L : Long.parseLong(lastEventId.trim());
        } catch (NumberFormatException ex) {
            after = 0L;
        }
        if (after <= 0) {
            return List.of();
        }
        return jdbc.query("""
                SELECT a.audit_key, a.action, a.actor, a.article_key, a.occurred_at, e.story_key, a.event_key
                FROM cluster.fact_audit a
                LEFT JOIN cluster.dim_event e ON e.event_key = a.event_key
                WHERE a.audit_key > ?
                ORDER BY a.audit_key
                FETCH FIRST 50 ROWS ONLY
                """, (rs, row) -> {
            String type = ActivityTypes.type(rs.getString("action"), rs.getString("actor"));
            if (type == null) {
                return null;
            }
            Long storyKey = Rates.nullableLong(rs, "story_key");
            Long eventKey = Rates.nullableLong(rs, "event_key");
            return new ManagementLiveEventDto(
                    rs.getLong("audit_key"),
                    type,
                    ActivityTypes.category(type, "cluster".equals(rs.getString("actor"))),
                    Rates.iso(Rates.instant(rs, "occurred_at")),
                    storyKey != null ? Refs.story(storyKey) : eventKey == null ? null : Refs.event(eventKey),
                    Rates.nullableLong(rs, "article_key"),
                    null);
        }, after).stream().filter(java.util.Objects::nonNull).toList();
    }

    private String storyRef(Long eventKey) {
        if (eventKey == null) {
            return null;
        }
        List<Long> stories = jdbc.query(
                "SELECT story_key FROM cluster.dim_event WHERE event_key = ?",
                (rs, row) -> Rates.nullableLong(rs, "story_key"), eventKey);
        Long storyKey = stories.isEmpty() ? null : stories.get(0);
        return storyKey == null ? Refs.event(eventKey) : Refs.story(storyKey);
    }

    private String publisherOf(String sourceCode) {
        List<String> codes = jdbc.queryForList("""
                SELECT publisher_code FROM ingest.dim_source WHERE source_code = ? AND is_current = TRUE
                """, String.class, sourceCode);
        return codes.isEmpty() ? sourceCode : codes.get(0);
    }

    public record Stats(int connections, long sent, long failed, Instant lastSent, Instant lastFailed) {
    }

    /** One queued write: a change event, or a heartbeat comment when {@code event} is null. */
    private record Frame(ManagementLiveEventDto event) {
        static final Frame HEARTBEAT = new Frame(null);
    }

    private static final class Client {
        final SseEmitter emitter;
        final ConcurrentLinkedDeque<Frame> queue = new ConcurrentLinkedDeque<>();
        final AtomicInteger size = new AtomicInteger();
        final AtomicBoolean scheduled = new AtomicBoolean();

        Client(SseEmitter emitter) {
            this.emitter = emitter;
        }

        void offer(Frame frame) {
            queue.addLast(frame);
            if (size.incrementAndGet() > MAX_QUEUED && queue.pollFirst() != null) {
                size.decrementAndGet();
            }
        }

        Frame poll() {
            Frame next = queue.pollFirst();
            if (next != null) {
                size.decrementAndGet();
            }
            return next;
        }
    }
}
