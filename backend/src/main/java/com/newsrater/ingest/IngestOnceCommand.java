package com.newsrater.ingest;

import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** {@code --ingest.source=<key>} runs one approved source on the same lease and does not poll. */
@Component
public class IngestOnceCommand implements ApplicationRunner {

    private final IngestPipeline pipeline;

    public IngestOnceCommand(IngestPipeline pipeline) {
        this.pipeline = pipeline;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("ingest.source")) {
            return;
        }
        List<String> values = args.getOptionValues("ingest.source");
        if (values == null || values.isEmpty() || values.get(0) == null || values.get(0).isBlank()) {
            return;
        }
        pipeline.recoverOutstanding();
        pipeline.runOne(values.get(0));
    }
}
