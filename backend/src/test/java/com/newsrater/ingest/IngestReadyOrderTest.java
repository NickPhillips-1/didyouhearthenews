package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.ingest.IngestSettings.SourceSpec;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class IngestReadyOrderTest {

    private static final String SOURCE_CODE = "briefing";

    @Test
    void applicationReadyReconcilesBeforeTheOneShotOpensARun() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        IngestSettings settings = fixtureSettings();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().addActiveProfile("ingest-box");
            context.registerBean("dataSource", DataSource.class, () -> dataSource);
            context.registerBean("ingestSettings", IngestSettings.class, () -> settings);
            context.registerBean("applicationArguments", ApplicationArguments.class,
                    () -> new DefaultApplicationArguments("--ingest.source=" + SOURCE_CODE));
            // Before SourceReconciler. Equal order would run the one-shot first, and runOne
            // would return before a current enabled row exists.
            context.registerBean("ingestOnceCommand", IngestOnceCommand.class);
            context.register(IngestTestBox.Beans.class);
            context.refresh();
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(runs(jdbc)).isZero();
            context.publishEvent(new ApplicationReadyEvent(
                    new SpringApplication(), new String[0], context, Duration.ZERO));
            assertThat(runs(jdbc)).isEqualTo(1);
        }
    }

    /** Fixture source only. {@code approved=true} here is not an outlet approval. */
    private static IngestSettings fixtureSettings() {
        SourceSpec spec = new SourceSpec();
        spec.setCode(SOURCE_CODE);
        spec.setPublisherCode("example");
        spec.setPublisherName("Example");
        spec.setDomains(List.of("example.com"));
        spec.setKind("FIXTURE");
        spec.setEndpoint("classpath:ingest/fixtures/briefing.json");
        spec.setApproved(true);
        IngestSettings settings = new IngestSettings();
        settings.setSources(List.of(spec));
        return settings;
    }

    private static int runs(JdbcTemplate jdbc) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_ingestion_run", Integer.class);
        return count == null ? 0 : count;
    }
}
