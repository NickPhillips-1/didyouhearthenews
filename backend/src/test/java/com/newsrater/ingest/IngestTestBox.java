package com.newsrater.ingest;

import com.newsrater.ingest.fetch.AtomFeedParser;
import com.newsrater.ingest.fetch.FixtureParser;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import com.newsrater.ingest.fetch.NewsSitemapParser;
import com.newsrater.ingest.fetch.RssFeedParser;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** One migrated H2 database and the ingest beans, without the web application. */
public final class IngestTestBox implements AutoCloseable {

    final DataSource dataSource;
    final JdbcTemplate jdbc;
    final AnnotationConfigApplicationContext context;
    final IngestPageWriter writer;
    final IngestLeaseService leases;
    final IngestPurge purge;
    final RawPayloadStore raw;
    final IngestPipeline pipeline;
    final SourceReconciler reconciler;
    final IngestSettings settings;

    private IngestTestBox(DataSource dataSource, IngestSettings settings) {
        this.dataSource = dataSource;
        this.settings = settings;
        this.context = new AnnotationConfigApplicationContext();
        context.getEnvironment().addActiveProfile("ingest-box");
        context.registerBean("dataSource", DataSource.class, () -> dataSource);
        context.registerBean("ingestSettings", IngestSettings.class, () -> settings);
        context.register(Beans.class);
        context.refresh();
        this.jdbc = context.getBean(JdbcTemplate.class);
        this.writer = context.getBean(IngestPageWriter.class);
        this.leases = context.getBean(IngestLeaseService.class);
        this.purge = context.getBean(IngestPurge.class);
        this.raw = context.getBean(RawPayloadStore.class);
        this.pipeline = context.getBean(IngestPipeline.class);
        this.reconciler = context.getBean(SourceReconciler.class);
    }

    public static DataSource emptyDatabase() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        ds.setUsername("sa");
        ds.setPassword("");
        return ds;
    }

    public static void migrate(DataSource ds) {
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:com/newsrater/db")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
    }

    static IngestTestBox open() {
        return open(new IngestSettings());
    }

    static IngestTestBox open(IngestSettings settings) {
        DataSource ds = emptyDatabase();
        migrate(ds);
        return new IngestTestBox(ds, settings);
    }

    @Override
    public void close() {
        context.close();
    }

    @Configuration
    @Profile("ingest-box")
    @EnableTransactionManagement
    static class Beans {
        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        IngestPageWriter ingestPageWriter(
                JdbcTemplate jdbc, ApplicationEventPublisher events, PlatformTransactionManager transactions) {
            return new IngestPageWriter(jdbc, events, transactions);
        }

        @Bean
        IngestLeaseService ingestLeaseService(JdbcTemplate jdbc) {
            return new IngestLeaseService(jdbc);
        }

        @Bean
        IngestPurge ingestPurge(JdbcTemplate jdbc) {
            return new IngestPurge(jdbc);
        }

        @Bean
        RawPayloadStore rawPayloadStore(JdbcTemplate jdbc) {
            return new RawPayloadStore(jdbc);
        }

        @Bean
        HttpsFetchClient httpsFetchClient() {
            return new HttpsFetchClient();
        }

        @Bean
        RssFeedParser rssFeedParser() {
            return new RssFeedParser();
        }

        @Bean
        AtomFeedParser atomFeedParser() {
            return new AtomFeedParser();
        }

        @Bean
        NewsSitemapParser newsSitemapParser() {
            return new NewsSitemapParser();
        }

        @Bean
        FixtureParser fixtureParser() {
            return new FixtureParser();
        }

        @Bean
        IngestPipeline ingestPipeline(IngestSettings ingestSettings, JdbcTemplate jdbc,
                                      IngestLeaseService leases, IngestPageWriter writer,
                                      RawPayloadStore raw, HttpsFetchClient client,
                                      RssFeedParser rss, AtomFeedParser atom, NewsSitemapParser newsSitemap,
                                      FixtureParser fixtures) {
            return new IngestPipeline(ingestSettings, jdbc, leases, writer, raw, client, rss, atom,
                    newsSitemap, fixtures);
        }

        @Bean
        SourceReconciler sourceReconciler(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                           IngestSettings ingestSettings, IngestPurge purge) {
            return new SourceReconciler(jdbc, transactions, ingestSettings, purge);
        }
    }
}
