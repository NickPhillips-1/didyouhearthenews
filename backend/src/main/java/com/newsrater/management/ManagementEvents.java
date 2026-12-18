package com.newsrater.management;

import com.newsrater.cluster.ClusterNoted;
import com.newsrater.dto.ManagementActivityDto;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Pushes committed cluster audit rows. A failed send drops that browser only. */
@Component
public class ManagementEvents {

    private final CopyOnWriteArrayList<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    private final ManagementStore store;

    public ManagementEvents(ManagementStore store) {
        this.store = store;
    }

    public SseEmitter open(String lastEventId) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));
        long after = 0L;
        if (lastEventId != null && !lastEventId.isBlank()) {
            try {
                after = Long.parseLong(lastEventId.trim());
            } catch (NumberFormatException ex) {
                after = 0L;
            }
        }
        if (after > 0) {
            for (ManagementActivityDto row : store.activityAfter(after, 50)) {
                send(emitter, row.auditKey(), row.action());
            }
        }
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNoted(ClusterNoted noted) {
        for (SseEmitter emitter : List.copyOf(emitters)) {
            send(emitter, noted.auditKey(), noted.action());
        }
    }

    private void send(SseEmitter emitter, long auditKey, String action) {
        try {
            emitter.send(SseEmitter.event()
                    .id(Long.toString(auditKey))
                    .name("cluster")
                    .data("{\"auditKey\":" + auditKey + ",\"action\":\"" + action + "\"}"));
        } catch (IOException | IllegalStateException ex) {
            emitters.remove(emitter);
            emitter.complete();
        }
    }
}
