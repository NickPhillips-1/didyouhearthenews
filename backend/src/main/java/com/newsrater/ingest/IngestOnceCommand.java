package com.newsrater.ingest;

import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** {@code --ingest.source=<key>} runs one approved source on the same lease and does not poll. */
@Component
public class IngestOnceCommand {

    private final IngestPipeline pipeline;
    private final ApplicationArguments arguments;

    public IngestOnceCommand(IngestPipeline pipeline, ApplicationArguments arguments) {
        this.pipeline = pipeline;
        this.arguments = arguments;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(1)
    public void onReady() {
        if (!arguments.containsOption("ingest.source")) {
            return;
        }
        List<String> values = arguments.getOptionValues("ingest.source");
        if (values == null || values.isEmpty() || values.get(0) == null || values.get(0).isBlank()) {
            return;
        }
        pipeline.recoverOutstanding();
        pipeline.runOne(values.get(0));
    }
}
