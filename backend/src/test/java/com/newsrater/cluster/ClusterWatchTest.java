package com.newsrater.cluster;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ClusterWatchDto;
import com.newsrater.ingest.IngestLeaseService;
import com.newsrater.ingest.IngestPageWriter;
import com.newsrater.ingest.LeaseTicket;
import com.newsrater.ingest.PreparedItem;
import com.newsrater.ingest.PreparedPage;
import com.newsrater.model.DateKeys;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:clusterwatch;DB_CLOSE_DELAY=-1",
        "spring.task.scheduling.enabled=false",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=true",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.ingest.poll-delay=3600000",
        "server.port=0"
})
class ClusterWatchTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeatureFlags flags;

    @Autowired
    private ClusterWatchService watch;

    @Autowired
    private IngestPageWriter writer;

    @Autowired
    private IngestLeaseService leases;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM cluster.fact_correction");
        jdbc.update("DELETE FROM cluster.fact_membership");
        jdbc.update("DELETE FROM cluster.fact_briefing");
        jdbc.update("DELETE FROM cluster.fact_audit");
        jdbc.update("DELETE FROM cluster.fact_posting");
        jdbc.update("DELETE FROM cluster.fact_feature");
        jdbc.update("DELETE FROM cluster.fact_run");
        jdbc.update("DELETE FROM cluster.fact_lesson");
        jdbc.update("DELETE FROM cluster.dim_event");
        jdbc.update("DELETE FROM PUBLIC.fact_article");
        jdbc.update("DELETE FROM PUBLIC.dim_story");
        jdbc.update("""
                DELETE FROM ingest.bridge_article_source
                WHERE article_key IN (
                    SELECT article_key FROM ingest.dim_article
                    WHERE canonical_url LIKE 'https://npr.org/cluster-watch/%'
                )
                """);
        jdbc.update("""
                DELETE FROM ingest.fact_article
                WHERE article_key IN (
                    SELECT article_key FROM ingest.dim_article
                    WHERE canonical_url LIKE 'https://npr.org/cluster-watch/%'
                )
                """);
        jdbc.update("""
                DELETE FROM ingest.dim_article
                WHERE canonical_url LIKE 'https://npr.org/cluster-watch/%'
                """);
        jdbc.update("""
                UPDATE ingest.ops_source_lease
                SET holder = NULL, lease_until = NULL
                WHERE source_code = 'npr-news'
                """);
        flags.setCluster(true);
        seedNprNews();
        watch.snapshot();
    }

    /** The configured source list is empty, so this test stores the NPR feed it collects from. */
    private void seedNprNews() {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        Integer publishers = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = 'npr' AND is_current = TRUE",
                Integer.class);
        if (publishers == null || publishers == 0) {
            jdbc.update("""
                    INSERT INTO ingest.dim_publisher (
                        publisher_code, name, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('npr', 'NPR', TRUE, ?, ?, ?, 'test', 'test', 1)
                    """, ts(now), ts(now), ts(now));
            jdbc.update("""
                    INSERT INTO ingest.dim_publisher_domain (
                        publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('npr', 'npr.org', ?, ?, 'test', 'test', 1)
                    """, ts(now), ts(now));
        }
        Integer sources = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_source WHERE source_code = 'npr-news' AND is_current = TRUE",
                Integer.class);
        if (sources == null || sources == 0) {
            jdbc.update("""
                    INSERT INTO ingest.dim_source (
                        source_code, publisher_code, kind, endpoint, approved, reviewed_at, enabled, is_current,
                        valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('npr-news', 'npr', 'RSS', 'https://feeds.npr.org/1001/rss.xml', TRUE, ?, TRUE, TRUE,
                            ?, ?, ?, 'test', 'test', 1)
                    """, ts(now), ts(now), ts(now), ts(now));
        }
        jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                SELECT 'npr-news', NULL, NULL, 0, ?, ?, 'test', 'test', NULL, 1
                WHERE NOT EXISTS (
                    SELECT 1 FROM ingest.ops_source_lease WHERE source_code = 'npr-news'
                )
                """, ts(now), ts(now));
    }

    @Test
    void ingestCommitClustersWhenTheFlagIsOn() {
        apply("https://npr.org/cluster-watch/live", "Senate passes the aviation safety bill");

        assertThat(state("https://npr.org/cluster-watch/live")).isIn("APPROVED", "PENDING");
        assertThat(count("cluster.fact_run")).isEqualTo(1);
    }

    @Test
    void ingestCommitWritesNoMembershipWhenTheFlagIsOff() {
        flags.setCluster(false);

        apply("https://npr.org/cluster-watch/off", "Senate passes a housing bill");

        assertThat(countWhere(
                "cluster.fact_membership m JOIN ingest.dim_article a ON a.article_key = m.article_key",
                "a.canonical_url = 'https://npr.org/cluster-watch/off'")).isZero();
        assertThat(count("cluster.fact_run")).isZero();
    }

    @Test
    void pastedUrlStaysUnlabeledAndLagClears() {
        String pasted = "https://npr.org/cluster-watch/pasted";
        long pastedKey = insertArticle(pasted, "Senate passes a pasted bill", Instant.now().minus(Duration.ofMinutes(30)));
        paste(pasted);
        ListAppender<ILoggingEvent> logs = attach();
        try {
            ClusterWatchDto skipped = watch.snapshot();
            assertThat(skipped.lagAlert()).isFalse();
            assertThat(skipped.unlabeled()).isZero();
            assertThat(skipped.oldestLagMs()).isZero();
            assertThat(memberships(pastedKey)).isZero();
            assertThat(messages(logs, Level.WARN)).isEmpty();

            long waiting = insertArticle(
                    "https://npr.org/cluster-watch/waiting",
                    "Senate passes an aviation bill",
                    Instant.now().minus(Duration.ofMinutes(10)));
            ClusterWatchDto lag = watch.snapshot();
            assertThat(lag.lagAlert()).isTrue();
            assertThat(lag.unlabeled()).isEqualTo(1);
            assertThat(lag.oldestLagMs()).isGreaterThan(Duration.ofMinutes(2).toMillis());
            assertThat(messages(logs, Level.WARN)).containsExactly(
                    "cluster.lag oldestMs=" + lag.oldestLagMs() + " unlabeled=" + lag.unlabeled());

            watch.snapshot();
            assertThat(messages(logs, Level.WARN)).hasSize(1);

            jdbc.update("UPDATE ingest.fact_article SET updated_at = ? WHERE article_key = ?", ts(Instant.now()), waiting);
            ClusterWatchDto clear = watch.snapshot();
            assertThat(clear.lagAlert()).isFalse();
            assertThat(messages(logs, Level.INFO)).containsExactly("cluster.lag clear");

            watch.snapshot();
            assertThat(messages(logs, Level.INFO)).containsExactly("cluster.lag clear");
            assertThat(memberships(pastedKey)).isZero();
        } finally {
            detach(logs);
        }
    }

    /**
     * Drift counts grouping corrections, not every human action. Answering a held article is a review
     * verdict: the algorithm asked, and it was not wrong. That is the 751% bug from the Management audit.
     */
    @Test
    void oneCorrectionDoesNotTripDriftAndTheFlagOffZerosTheSnapshot() {
        Instant now = Instant.now();
        for (int i = 0; i < 20; i++) {
            audit("CREATE", "cluster", now, "Created " + i);
        }
        correction("REMOVE_ARTICLE", true, now);
        correction("REJECT_ARTICLE", false, now);
        correction("APPROVE_ARTICLE", false, now);
        correction("NOT_SURE", false, now);
        correction("MOVE_ARTICLE", true, now.minus(Duration.ofDays(2)));
        run(19, 6, now);
        run(100, 100, now.minus(Duration.ofDays(3)));

        ClusterWatchDto snap = watch.snapshot();
        assertThat(snap.driftAlert()).isFalse();
        assertThat(snap.corrections()).isEqualTo(1);
        assertThat(snap.decisions()).isEqualTo(20);
        assertThat(snap.reviewRate()).isCloseTo(6d / 19d, org.assertj.core.data.Offset.offset(0.000001));
        assertThat(snap.recent()).isNotEmpty();

        flags.setCluster(false);
        ClusterWatchDto off = watch.snapshot();
        assertThat(off.enabled()).isFalse();
        assertThat(off.lagAlert()).isFalse();
        assertThat(off.driftAlert()).isFalse();
        assertThat(off.unlabeled()).isZero();
        assertThat(off.oldestLagMs()).isZero();
        assertThat(off.corrections()).isZero();
        assertThat(off.decisions()).isZero();
        assertThat(off.correctionRate()).isZero();
        assertThat(off.reviewRate()).isZero();
        assertThat(off.recent()).isEmpty();
        assertThat(off.runs()).isEmpty();
    }

    @Test
    void reviewDecisionCarriesTheVetoObjectAndCandidate() {
        Instant now = Instant.now();
        long core = insertArticle(
                "https://npr.org/cluster-watch/core",
                "Senate passes the aviation safety bill",
                now);
        long held = insertArticle(
                "https://npr.org/cluster-watch/held",
                "House blocks a different aviation bill",
                now);
        long eventKey = insertEvent(core, "Senate passes the aviation safety bill", now);
        jdbc.update("""
                INSERT INTO cluster.fact_membership (
                    article_key, event_key, state, object_score, cosine, entity_score, time_score,
                    lemma_score, place_score, veto, actor)
                VALUES (?, ?, 'PENDING', 0.2, 0.1, 0, 0.5, 1, 1, 'DIFFERENT_OBJECT', 'cluster')
                """, held, eventKey);
        jdbc.update("""
                INSERT INTO cluster.fact_feature (
                    article_key, embedder_version, headline, normalized_headline, content_hash, embedding,
                    action_lemma, object_tokens, publisher_code)
                VALUES (?, 'hashing-v1', ?, ?, 'hash', '[]', 'block', 'aviation bill', 'npr')
                """, held, "House blocks a different aviation bill", "house blocks a different aviation bill");
        jdbc.update("""
                INSERT INTO cluster.fact_audit (action, event_key, article_key, actor, detail, occurred_at)
                VALUES ('REVIEW', ?, ?, 'cluster', 'DIFFERENT_OBJECT', ?)
                """, eventKey, held, ts(now));

        var decision = watch.snapshot().recent().get(0);
        assertThat(decision.action()).isEqualTo("REVIEW");
        assertThat(decision.veto()).isEqualTo("DIFFERENT_OBJECT");
        assertThat(decision.objectTokens()).isEqualTo("aviation bill");
        assertThat(decision.candidateTitle()).isEqualTo("Senate passes the aviation safety bill");
        assertThat(decision.lemma()).isEqualTo("block");
        assertThat(decision.objectScore()).isEqualTo(0.2);
    }

    @Test
    void fewerThanTwentyDecisionsDoesNotTripDrift() {
        Instant now = Instant.now();
        for (int i = 0; i < 19; i++) {
            audit("CREATE", "cluster", now, "Created " + i);
            correction("REMOVE_ARTICLE", true, now);
        }

        ClusterWatchDto snap = watch.snapshot();
        assertThat(snap.decisions()).isEqualTo(19);
        assertThat(snap.corrections()).isEqualTo(19);
        assertThat(snap.driftAlert()).isFalse();
    }

    /** Rejecting held articles in bulk is the administrator's 751% case. The rate stays at zero. */
    @Test
    void answeringHeldArticlesInBulkLeavesTheRateAtZero() {
        Instant now = Instant.now();
        for (int i = 0; i < 20; i++) {
            audit("CREATE", "cluster", now, "Created " + i);
        }
        for (int i = 0; i < 200; i++) {
            correction("REJECT_ARTICLE", false, now);
        }

        ClusterWatchDto snap = watch.snapshot();
        assertThat(snap.corrections()).isZero();
        assertThat(snap.decisions()).isEqualTo(20);
        assertThat(snap.correctionRate()).isZero();
        assertThat(snap.driftAlert()).isFalse();
    }

    @Test
    void driftWarnsOnceThenClears() {
        Instant now = Instant.now();
        for (int i = 0; i < 20; i++) {
            audit("CREATE", "cluster", now, "Created " + i);
        }
        correction("REMOVE_ARTICLE", true, now);
        correction("APPROVE_ARTICLE", false, now);
        correction("REJECT_ARTICLE", false, now);
        run(19, 6, now);

        ListAppender<ILoggingEvent> logs = attach();
        try {
            ClusterWatchDto below = watch.snapshot();
            assertThat(below.driftAlert()).isFalse();
            assertThat(below.corrections()).isEqualTo(1);
            assertThat(messages(logs, Level.WARN)).isEmpty();

            correction("REMOVE_ARTICLE", true, now);
            correction("SEPARATE_ARTICLES", true, now);
            correction("MOVE_ARTICLE", true, now);
            ClusterWatchDto above = watch.snapshot();
            assertThat(above.driftAlert()).isTrue();
            assertThat(above.corrections()).isEqualTo(4);
            assertThat(above.decisions()).isEqualTo(20);
            assertThat(above.correctionRate()).isEqualTo(0.2);
            assertThat(messages(logs, Level.WARN)).containsExactly(
                    "cluster.drift rate=" + above.correctionRate()
                            + " corrections=" + above.corrections()
                            + " decisions=" + above.decisions()
                            + " reviewRate=" + above.reviewRate());

            watch.snapshot();
            assertThat(messages(logs, Level.WARN)).hasSize(1);

            jdbc.update("""
                    DELETE FROM cluster.fact_correction
                    WHERE correction_key IN (
                        SELECT correction_key FROM cluster.fact_correction
                        WHERE grouping_correction = TRUE
                        ORDER BY correction_key DESC
                        FETCH FIRST 1 ROW ONLY
                    )
                    """);
            ClusterWatchDto clear = watch.snapshot();
            assertThat(clear.corrections()).isEqualTo(3);
            assertThat(clear.driftAlert()).isFalse();
            assertThat(messages(logs, Level.INFO)).containsExactly("cluster.drift clear");

            watch.snapshot();
            assertThat(messages(logs, Level.INFO)).containsExactly("cluster.drift clear");
        } finally {
            detach(logs);
        }
    }

    private void apply(String url, String headline) {
        LeaseTicket ticket = leases.acquire("npr-news", "cluster-watch", Duration.ofMinutes(5)).orElseThrow();
        long run = writer.openRun(ticket);
        Instant published = Instant.parse("2026-12-17T15:00:00Z");
        writer.apply(new PreparedPage(
                "npr-news",
                "npr",
                run,
                ticket.holder(),
                ticket.generation(),
                null,
                "watch",
                null,
                null,
                List.of(new PreparedItem(url, url, headline, null, null, null, null, published, published, null)),
                null,
                null,
                null,
                false,
                false,
                false));
        leases.release(ticket);
    }

    private long insertArticle(String url, String headline, Instant updated) {
        Instant published = Instant.parse("2026-12-17T12:00:00Z");
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO ingest.dim_article (
                        publisher_code, canonical_url, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('npr', ?, ?, ?, 'test', 'test', 1)
                    """, new String[] {"article_key"});
            ps.setString(1, url);
            ps.setObject(2, OffsetDateTime.ofInstant(updated, ZoneOffset.UTC));
            ps.setObject(3, OffsetDateTime.ofInstant(updated, ZoneOffset.UTC));
            return ps;
        }, keys);
        long articleKey = keys.getKey().longValue();
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'npr', ?, ?, ?, ?, ?, 'test', 'test', 1)
                """,
                articleKey, headline, ts(published), DateKeys.toKey(published), ts(updated), ts(updated));
        return articleKey;
    }

    private long insertEvent(long coreArticleKey, String headline, Instant opened) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO cluster.dim_event (
                        core_article_key, core_headline, member_version, opened_at)
                    VALUES (?, ?, 0, ?)
                    """, new String[] {"event_key"});
            ps.setLong(1, coreArticleKey);
            ps.setString(2, headline);
            ps.setObject(3, OffsetDateTime.ofInstant(opened, ZoneOffset.UTC));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private void paste(String url) {
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO PUBLIC.dim_story (title, origin, created_at, created_date_key)
                VALUES ('Pasted', 'MANUAL', ?, ?)
                """, ts(now), DateKeys.toKey(now));
        Long storyKey = jdbc.queryForObject("SELECT MAX(story_key) FROM PUBLIC.dim_story", Long.class);
        jdbc.update("""
                INSERT INTO PUBLIC.fact_article (url, title, story_key, fetch_status, domain)
                VALUES (?, 'Pasted', ?, 'OK', 'npr.org')
                """, url, storyKey);
    }

    private void audit(String action, String actor, Instant when, String detail) {
        jdbc.update("""
                INSERT INTO cluster.fact_audit (action, event_key, article_key, actor, detail, occurred_at)
                VALUES (?, NULL, NULL, ?, ?, ?)
                """, action, actor, detail, ts(when));
    }

    /** One administrator verdict. Only a grouping correction counts towards drift. */
    private void correction(String kind, boolean groupingCorrection, Instant when) {
        jdbc.update("""
                INSERT INTO cluster.fact_correction (
                    kind, grouping_correction, review_verdict, origin, actor, occurred_at)
                VALUES (?, ?, TRUE, 'NEEDS_REVIEW', 'editor', ?)
                """, kind, groupingCorrection, ts(when));
    }

    private void run(int seen, int reviewed, Instant when) {
        jdbc.update("""
                INSERT INTO cluster.fact_run (
                    articles_seen, cache_hits, candidates_scored, assigned, created, reviewed, elapsed_ms, started_at)
                VALUES (?, 0, 0, 0, 0, ?, 1, ?)
                """, seen, reviewed, ts(when));
    }

    private String state(String url) {
        return jdbc.queryForObject("""
                SELECT m.state FROM cluster.fact_membership m
                JOIN ingest.dim_article a ON a.article_key = m.article_key
                WHERE a.canonical_url = ?
                """, String.class, url);
    }

    private int memberships(long articleKey) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cluster.fact_membership WHERE article_key = ?", Integer.class, articleKey);
        return count == null ? 0 : count;
    }

    private int count(String table) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private int countWhere(String table, String where) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + where, Integer.class);
        return count == null ? 0 : count;
    }

    private ListAppender<ILoggingEvent> attach() {
        Logger logger = (Logger) LoggerFactory.getLogger(ClusterWatchService.class);
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detach(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(ClusterWatchService.class);
        logger.detachAppender(appender);
    }

    private static List<String> messages(ListAppender<ILoggingEvent> appender, Level level) {
        return appender.list.stream()
                .filter(event -> event.getLevel().equals(level))
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
    }
}
