package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.IngestSettings.SourceSpec;
import com.newsrater.ingest.fetch.AtomFeedParser;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.FixtureParser;
import com.newsrater.ingest.fetch.HttpsFetchClient;
import com.newsrater.ingest.fetch.IngestFetchException;
import com.newsrater.ingest.fetch.NewsSitemapParser;
import com.newsrater.ingest.fetch.RssFeedParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

class IngestEngineTest {

    private static final String HEADLINE = "Council adopts the harbor plan";

    private IngestTestBox box;

    @BeforeEach
    void setUp() {
        box = IngestTestBox.open();
        seedSource("wire", null);
    }

    @AfterEach
    void tearDown() {
        box.close();
    }

    @Test
    void failedCheckpointLeavesNoFactAndRetryInsertsOne() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.failNextCheckpoint();
        assertThatThrownBy(() -> box.writer.apply(page(ticket, run, List.of(item("g1", HEADLINE)), "etag-new")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("ingest.fact_article")).isZero();
        assertThat(count("ingest.fact_article_observation")).isZero();
        assertThat(count("ingest.ops_source_checkpoint")).isZero();

        box.writer.apply(page(ticket, run, List.of(item("g1", HEADLINE)), "etag-new"));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT etag FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'", String.class))
                .isEqualTo("etag-new");
    }

    @Test
    void existingCursorIsUnchangedWhenTheCheckpointStatementFails() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, run, List.of(item("g1", "First")), "etag-old"));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        box.writer.failNextCheckpoint();
        assertThatThrownBy(() -> box.writer.apply(page(ticket, run, List.of(item("g2", "Second")), "etag-new")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT etag FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'", String.class))
                .isEqualTo("etag-old");
        box.writer.apply(page(ticket, run, List.of(item("g2", "Second")), "etag-new"));
        assertThat(count("ingest.fact_article")).isEqualTo(2);
    }

    @Test
    void twoThreadsWithAnExpiredLeaseLeaveTheWinnersFence() throws Exception {
        LeaseTicket first = acquire("worker-a");
        long firstRun = box.writer.openRun(first);
        box.jdbc.update(
                "UPDATE ingest.ops_source_lease SET lease_until = ? WHERE source_code = 'wire'",
                SqlTime.ts(Instant.now().minusSeconds(5)));
        LeaseTicket second = box.leases.acquire("wire", "worker-b", Duration.ofMinutes(5)).orElseThrow();
        long secondRun = box.writer.openRun(second);
        CyclicBarrier barrier = new CyclicBarrier(2);
        AtomicReference<Throwable> loser = new AtomicReference<>();
        AtomicReference<Throwable> winner = new AtomicReference<>();
        Thread a = new Thread(() -> applyRacing(first, firstRun, barrier, loser));
        Thread b = new Thread(() -> applyRacing(second, secondRun, barrier, winner));
        a.start();
        b.start();
        a.join();
        b.join();
        assertThat(loser.get()).isInstanceOf(StaleFenceException.class);
        assertThat(winner.get()).isNull();
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT fence_generation FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'",
                Long.class)).isEqualTo(second.generation());
    }

    @Test
    void sameDedupKeyUpdatesTheHeadlineInPlace() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, run, List.of(item("g1", "Old headline")), "e1"));
        Instant firstSeen = box.jdbc.queryForObject(
                "SELECT first_seen FROM ingest.bridge_article_source WHERE dedup_key = 'g1'", Instant.class);
        int audits = updateAudits();
        long second = box.writer.openRun(ticket);
        PreparedItem edited = new PreparedItem(
                "g1", "https://example.com/g1", "New headline", "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-02T15:00:00Z"), null);
        box.writer.apply(page(ticket, second, List.of(edited), "e2"));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT headline FROM ingest.fact_article", String.class)).isEqualTo("New headline");
        assertThat(box.jdbc.queryForObject(
                "SELECT first_seen FROM ingest.bridge_article_source WHERE dedup_key = 'g1'", Instant.class))
                .isEqualTo(firstSeen);
        assertThat(updateAudits() - audits).isEqualTo(1);
        assertThat(box.jdbc.queryForObject("""
                SELECT value_hash FROM ingest.fact_row_audit
                WHERE action = 'UPDATE' AND field_name = 'headline'
                """, String.class)).isEqualTo(ContentHash.sha256("New headline"));
    }

    @Test
    void aLaterDocumentThatOmitsAnItemDoesNotDeleteIt() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, run, List.of(item("keep", "Stay"), item("drop-from-feed", "Gone from feed")), "e1"));
        assertThat(box.writer).isNotNull();
        assertThat(box.jdbc.queryForObject(
                "SELECT status FROM ingest.fact_ingestion_run WHERE run_key = ?", String.class, run))
                .isEqualTo("OPEN");
        long second = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, second, List.of(item("keep", "Stay")), "e2"));
        assertThat(box.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_article WHERE headline = 'Gone from feed'", Integer.class))
                .isEqualTo(1);
        box.writer.close(run, "SUCCEEDED");
    }

    @Test
    void missingIdentityAndOutOfRangeDateRejectWithoutBlockingTheCursor() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        PreparedItem missing = new PreparedItem(
                null, null, "no identity", null, null, null, null, null, null, null);
        PreparedItem ancient = new PreparedItem(
                "old", "https://example.com/old", "ancient", null, null, null, null,
                Instant.parse("1899-12-31T00:00:00Z"), Instant.parse("1899-12-31T00:00:00Z"), null);
        box.writer.apply(page(ticket, run, List.of(missing, ancient, item("good", "Kept")), "etag-advanced"));
        assertThat(box.jdbc.queryForList("""
                SELECT outcome FROM ingest.fact_article_observation WHERE run_key = ? ORDER BY outcome
                """, String.class, run)).containsExactly("REJECT", "REJECT", "UPDATED");
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT etag FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'", String.class))
                .isEqualTo("etag-advanced");
    }

    @Test
    void theSameFixtureAppliedTwiceKeepsFactAndBridgeCounts() {
        FixtureParser parser = new FixtureParser();
        byte[] body = parser.read("classpath:ingest/fixtures/briefing.json");
        LeaseTicket ticket = acquire("worker-a");
        long first = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, first, parser.items(body), "fix-1"));
        int facts = count("ingest.fact_article");
        int bridges = count("ingest.bridge_article_source");
        long second = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, second, parser.items(body), "fix-1"));
        assertThat(count("ingest.fact_article")).isEqualTo(facts);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article_observation
                WHERE run_key = ? AND outcome = 'UNCHANGED'
                """, Integer.class, second)).isEqualTo(facts);
        box.jdbc.update("DELETE FROM ingest.bridge_article_source WHERE source_code = 'wire'");
        box.jdbc.update("DELETE FROM ingest.fact_article");
        box.jdbc.update("DELETE FROM ingest.dim_article");
        long third = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, third, parser.items(body), "fix-2"));
        assertThat(count("ingest.fact_article")).isEqualTo(facts);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);
    }

    @Test
    void replayOfACommittedPageDoesNotInsertASecondFact() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        PreparedPage document = page(ticket, run, List.of(item("g1", HEADLINE)), "e1");
        box.writer.apply(document);
        long again = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, again, List.of(item("g1", HEADLINE)), "e1"));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
    }

    @Test
    void purgeOfDifferingHeadlinesNullsTheColumnAndMatchingHashesKeepIt() {
        long other = insertPermission(Instant.parse("2030-01-01T00:00:00Z"));
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        long firstPermission = box.jdbc.queryForObject("""
                SELECT permission_key FROM ingest.dim_permission
                WHERE publisher_code IS NULL AND is_current = TRUE
                """, Long.class);
        box.writer.apply(page(ticket, run, firstPermission, List.of(item("a", "Alpha headline")), "e1"));
        seedSource("wire-b", null);
        LeaseTicket otherTicket = box.leases.acquire("wire-b", "worker-b", Duration.ofMinutes(5)).orElseThrow();
        long otherRun = box.writer.openRun(otherTicket);
        PreparedItem different = new PreparedItem(
                "b", "https://example.com/a", "Beta headline", "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-03T15:00:00Z"), null);
        box.writer.apply(new PreparedPage(
                "wire-b", "example", otherRun, otherTicket.holder(), otherTicket.generation(),
                other, null, null, null, List.of(different), null, null, null, false, false, false));
        box.purge.purgePermission(other);
        assertThat(box.jdbc.queryForObject("SELECT headline FROM ingest.fact_article", String.class)).isNull();

        box.jdbc.update("UPDATE ingest.fact_article SET headline = 'Same headline', permission_key = ?", firstPermission);
        box.jdbc.update("""
                UPDATE ingest.bridge_article_source
                SET headline_hash = ?, permission_key = ?
                WHERE source_code = 'wire'
                """, ContentHash.sha256("Same headline"), firstPermission);
        box.jdbc.update("""
                UPDATE ingest.bridge_article_source
                SET headline_hash = ?, permission_key = ?
                WHERE source_code = 'wire-b'
                """, ContentHash.sha256("Same headline"), other);
        box.purge.purgePermission(other);
        assertThat(box.jdbc.queryForObject("SELECT headline FROM ingest.fact_article", String.class))
                .isEqualTo("Same headline");
        assertThat(box.jdbc.queryForObject("SELECT permission_key FROM ingest.fact_article", Long.class))
                .isEqualTo(firstPermission);
    }

    @Test
    void purgeOfAGrantedRowRemovesTextAndRawBytesButKeepsTheBridge() {
        long grant = insertPermission(Instant.parse("2030-06-01T00:00:00Z"));
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.raw.commit("wire", run, grant, HEADLINE.getBytes(), Instant.parse("2030-06-01T00:00:00Z"),
                "e", null, null);
        box.writer.apply(page(ticket, run, grant, List.of(item("g1", HEADLINE)), "e"));
        assertThat(count("ingest.raw_payload")).isEqualTo(1);
        box.purge.purgePermission(grant);
        assertThat(box.jdbc.queryForObject("SELECT headline FROM ingest.fact_article", String.class)).isNull();
        assertThat(count("ingest.raw_payload")).isZero();
        assertThat(count("ingest.bridge_article_source")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT headline_hash FROM ingest.bridge_article_source", String.class)).isNotNull();
        String auditBlob = String.join("\n", box.jdbc.queryForList("""
                SELECT COALESCE(action, '') || ' ' || COALESCE(field_name, '') || ' ' || COALESCE(value_hash, '')
                FROM ingest.fact_row_audit
                """, String.class));
        assertThat(auditBlob).doesNotContain(HEADLINE);
        String observations = String.join("\n", box.jdbc.queryForList("""
                SELECT COALESCE(outcome, '') || ' ' || COALESCE(error_code, '') || ' ' || COALESCE(dedup_key, '')
                FROM ingest.fact_article_observation
                """, String.class));
        assertThat(observations).doesNotContain(HEADLINE);
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article WHERE permission_key = ?
                """, Integer.class, grant)).isZero();
    }

    @Test
    void twoCurrentSourcesAndTwoDefaultPermissionsAreRejected() {
        assertThatThrownBy(() -> box.jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, approved, enabled, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('wire', 'example', 'RSS', FALSE, FALSE, TRUE, CURRENT_TIMESTAMP(6),
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'ingest', 'ingest', 1)
                """)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> box.jdbc.update("""
                INSERT INTO ingest.dim_permission (
                    publisher_code, expires_at, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (NULL, NULL, TRUE, CURRENT_TIMESTAMP(6),
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'ingest', 'ingest', 1)
                """)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> box.jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, approved, reviewed_at, enabled, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('open-gate', 'example', 'RSS', FALSE, NULL, TRUE, TRUE, CURRENT_TIMESTAMP(6),
                    CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'ingest', 'ingest', 1)
                """)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void reimportAfterEndpointOrNameChangeDoesNotOpenAnotherArticle() {
        box.close();
        IngestSettings settings = new IngestSettings();
        SourceSpec spec = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        settings.setSources(new ArrayList<>(List.of(spec)));
        box = IngestTestBox.open(settings);
        box.reconciler.reconcile();
        box.pipeline.runOne("wire");
        int articles = count("ingest.dim_article");
        int bridges = count("ingest.bridge_article_source");
        assertThat(currentRows("ingest.dim_source")).isEqualTo(1);
        spec.setEndpoint("classpath:ingest/fixtures/briefing-page2.json");
        box.reconciler.reconcile();
        box.pipeline.runOne("wire");
        assertThat(currentRows("ingest.dim_source")).isEqualTo(1);
        assertThat(count("ingest.dim_article")).isEqualTo(articles);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);
        spec.setPublisherName("Example Renamed");
        box.reconciler.reconcile();
        box.pipeline.runOne("wire");
        assertThat(currentRows("ingest.dim_publisher")).isEqualTo(1);
        assertThat(count("ingest.dim_article")).isEqualTo(articles);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);
    }

    @Test
    void anOlderDocumentDoesNotReplaceNewerText() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        PreparedItem newer = new PreparedItem(
                "g1", "https://example.com/g1", "Newer", "lede", null, null, null,
                Instant.parse("2024-06-02T15:00:00Z"), Instant.parse("2024-06-02T15:00:00Z"), null);
        box.writer.apply(page(ticket, run, List.of(newer), "e1"));
        box.jdbc.update("""
                UPDATE ingest.bridge_article_source
                SET headline_hash = ?
                WHERE dedup_key = 'g1'
                """, ContentHash.sha256("stale"));
        long second = box.writer.openRun(ticket);
        PreparedItem older = new PreparedItem(
                "g1", "https://example.com/g1", "Older", "other lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
        box.writer.apply(page(ticket, second, List.of(older), "e2"));
        assertThat(box.jdbc.queryForObject("SELECT headline FROM ingest.fact_article", String.class))
                .isEqualTo("Newer");
        assertThat(box.jdbc.queryForObject(
                "SELECT headline_hash FROM ingest.bridge_article_source WHERE dedup_key = 'g1'",
                String.class)).isEqualTo(ContentHash.sha256("Newer"));
        assertThat(box.jdbc.queryForObject(
                "SELECT excerpt_hash FROM ingest.bridge_article_source WHERE dedup_key = 'g1'",
                String.class)).isEqualTo(ContentHash.sha256("lede"));
    }

    @Test
    void omittedPermittedFieldsStoresExcerpt() {
        SourceSpec source = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        assertThat(source.getPermittedFields()).isNull();
        reconcileAndRun(source);
        assertThat(box.jdbc.queryForObject("""
                SELECT excerpt FROM ingest.fact_article WHERE headline = 'Council adopts the budget'
                """, String.class)).isEqualTo("Members voted 7 to 2.");
    }

    @Test
    void emptyPermittedFieldsStoresNoText() {
        SourceSpec source = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        source.setPermittedFields(List.of());
        reconcileAndRun(source);
        assertThat(count("ingest.fact_article")).isEqualTo(2);
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article
                WHERE headline IS NOT NULL
                   OR excerpt IS NOT NULL
                   OR image_url IS NOT NULL
                   OR byline IS NOT NULL
                   OR body IS NOT NULL
                """, Integer.class)).isZero();
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.bridge_article_source
                WHERE headline_hash IS NOT NULL
                   OR excerpt_hash IS NOT NULL
                   OR image_url_hash IS NOT NULL
                   OR byline_hash IS NOT NULL
                   OR body_hash IS NOT NULL
                """, Integer.class)).isZero();
    }

    @Test
    void headlineOnlyListStoresHeadlineAndNullsTheOtherTextOnInsertAndUpdate() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, run, List.of(textItem("g1", "First")), "e1",
                List.of("headline"), null, null));
        assertStoredText("First", null, null, null, null);
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_row_audit
                WHERE action = 'INSERT'
                  AND field_name IN ('excerpt', 'image_url', 'byline', 'body')
                """, Integer.class)).isZero();
        assertThat(box.jdbc.queryForObject(
                "SELECT headline_hash FROM ingest.bridge_article_source WHERE dedup_key = 'g1'",
                String.class)).isEqualTo(ContentHash.sha256("First"));
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.bridge_article_source
                WHERE dedup_key = 'g1'
                  AND (excerpt_hash IS NOT NULL
                    OR image_url_hash IS NOT NULL
                    OR byline_hash IS NOT NULL
                    OR body_hash IS NOT NULL)
                """, Integer.class)).isZero();

        long second = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, second, List.of(textItem("g2", "Kept")), "e2"));
        assertThat(box.jdbc.queryForObject(
                "SELECT excerpt FROM ingest.fact_article WHERE headline = 'Kept'", String.class))
                .isEqualTo("lede");
        int articles = count("ingest.dim_article");
        int bridges = count("ingest.bridge_article_source");

        long third = box.writer.openRun(ticket);
        PreparedItem edited = new PreparedItem(
                "g2", "https://example.com/g2", "Kept again", "replacement lede",
                "https://example.com/images/g2b.jpg", "Grace Hopper", "Replacement body.",
                Instant.parse("2024-06-03T15:00:00Z"), Instant.parse("2024-06-03T15:00:00Z"), null);
        box.writer.apply(page(ticket, third, List.of(edited), "e3", List.of("headline"), null, null));
        assertStoredText("Kept again", null, null, null, null);
        assertThat(box.jdbc.queryForObject(
                "SELECT headline_hash FROM ingest.bridge_article_source WHERE dedup_key = 'g2'",
                String.class)).isEqualTo(ContentHash.sha256("Kept again"));
        assertThat(box.jdbc.queryForObject(
                "SELECT excerpt_hash FROM ingest.bridge_article_source WHERE dedup_key = 'g2'",
                String.class)).isNull();
        assertThat(count("ingest.dim_article")).isEqualTo(articles);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);

        long fourth = box.writer.openRun(ticket);
        box.writer.apply(page(ticket, fourth, List.of(edited), "e3", List.of("headline"), null, null));
        assertStoredText("Kept again", null, null, null, null);
        assertThat(count("ingest.dim_article")).isEqualTo(articles);
        assertThat(count("ingest.bridge_article_source")).isEqualTo(bridges);
    }

    @Test
    void hostPathRejectsAMatchingHostOnAnotherPath() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        PreparedItem otherPath = new PreparedItem(
                "apod", "https://www.example.com/apod/today", "Astronomy picture", "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
        PreparedItem release = new PreparedItem(
                "release", "https://www.example.com/news-release/harbor", "Harbor plan", "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
        box.writer.apply(page(ticket, run, List.of(otherPath, release), "e1",
                null, "example.com", "/news-release/"));
        assertThat(box.jdbc.queryForObject("""
                SELECT error_code FROM ingest.fact_article_observation WHERE dedup_key = 'apod'
                """, String.class)).isEqualTo(RejectCodes.HOST_PATH);
        assertThat(box.jdbc.queryForObject("""
                SELECT outcome FROM ingest.fact_article_observation WHERE dedup_key = 'release'
                """, String.class)).isEqualTo("UPDATED");
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT canonical_url FROM ingest.dim_article", String.class))
                .isEqualTo("https://example.com/news-release/harbor");
    }

    @Test
    void sourceRequireHostAndPathRejectsADifferentPath() {
        SourceSpec source = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        source.setRequireHost("example.com");
        source.setRequirePath("/city-council");
        reconcileAndRun(source);
        assertThat(box.jdbc.queryForObject("""
                SELECT outcome FROM ingest.fact_article_observation WHERE dedup_key = 'story-1'
                """, String.class)).isEqualTo("UPDATED");
        assertThat(box.jdbc.queryForObject("""
                SELECT error_code FROM ingest.fact_article_observation WHERE dedup_key = 'story-2'
                """, String.class)).isEqualTo(RejectCodes.HOST_PATH);
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT canonical_url FROM ingest.dim_article", String.class))
                .isEqualTo("https://example.com/city-council");
    }

    @Test
    void unsetRequireFieldsStillInsertAnOffHostItemWithNullCanonicalUrl() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        PreparedItem offHost = new PreparedItem(
                "off", "https://www.nasa.gov/news-release/story", "Elsewhere", "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
        box.writer.apply(page(ticket, run, List.of(offHost), "e1"));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(box.jdbc.queryForObject(
                "SELECT canonical_url FROM ingest.dim_article", String.class)).isNull();
        assertThat(box.jdbc.queryForObject(
                "SELECT headline FROM ingest.fact_article", String.class)).isEqualTo("Elsewhere");
        assertThat(box.jdbc.queryForObject("""
                SELECT outcome FROM ingest.fact_article_observation WHERE dedup_key = 'off'
                """, String.class)).isEqualTo("UPDATED");
    }

    @Test
    void politicsScopeDropsTheHarborUrlWithoutAnObservation() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("harbor", "https://www.example.com/news-release/harbor", "Harbor plan"),
                story("senate-kept", "https://example.com/politics/senate-vote", "Senate passes the bill"),
                storyAt("ancient-senate", "https://example.com/senate-ancient", "Senate meets in the archive",
                        "1899-12-31T00:00:00Z")), false, false));
        assertThat(observationsFor("harbor")).isZero();
        assertThat(headlines()).containsExactly("Senate passes the bill");
        assertThat(box.jdbc.queryForObject("""
                SELECT error_code FROM ingest.fact_article_observation WHERE dedup_key = 'ancient-senate'
                """, String.class)).isEqualTo(RejectCodes.DATE_OUT_OF_RANGE);
    }

    @Test
    void politicsScopeKeepsSampleSignalsAndDropsTheRest() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("congress", "https://www.npr.org/2026/11/30/nx-s1-6043189/twins",
                        "These identical twins are making history, with one replacing the other in Congress"),
                story("senate", "https://www.npr.org/2026/11/30/nx-s1-6045928/majority-leader",
                        "What does a Senate majority leader actually do anyway?"),
                story("scotus", "https://www.npr.org/2026/11/30/g-s1-155272/gun-laws",
                        "The Supreme Court case that could change America's gun laws"),
                story("white-house", "https://www.nytimes.com/2026/11/30/us/white-house-ally-watchdog.html",
                        "An ally could soon assume a watchdog role"),
                story("immigration", "https://www.axios.com/2026/11/30/democrats-border-immigration-asylum",
                        "Dems' coming border war"),
                story("kbj",
                        "https://nypost.com/2026/11/30/us-news/ketanji-brown-jackson-supreme-court-green-card-case",
                        "Ketanji Brown Jackson shockingly grills pro-immigration plaintiffs in Supreme Court green card case"),
                story("local", "https://www.example.com/politics/school-board-budget",
                        "School board adopts a budget"),
                story("pokemon", "https://nypost.com/2026/11/30/us-news/florida-ups-worker-pokemon-cards",
                        "Florida UPS worker accused of stealing a shipment of Pokemon cards"),
                story("abc-football", "https://abcnews.com/Politics/wireStory/falcons-quarterback-138545941",
                        "Losses continue to mount for a struggling quarterback"),
                story("bbc", "https://www.bbc.co.uk/news/articles/cmqj5envp778o",
                        "No10 shelves immediate plans to strip Lord Mandelson of his peerage"),
                story("cypriot", "https://www.cnn.com/2026/11/30/world/cypriot-president",
                        "Cypriot president arrives for talks"),
                story("encryption",
                        "https://www.npr.org/2026/11/30/nx-s1-6058206/anthropic-ai-lattice-advanced-encryption",
                        "Anthropic has found a theoretical way to crack advanced encryption"),
                story("opinion", "https://www.example.com/2026/11/30/pass-the-bill",
                        "Opinion: Congress should pass the bill"),
                story("howto", "https://www.propublica.org/article/how-to-read-a-hospital-inspection",
                        "How to read a hospital inspection report"),
                story("congressional", "https://www.npr.org/2026/11/30/nx-s1-2/leaders-meet",
                        "Congressional leaders meet on the budget"),
                story("permitting",
                        "https://www.npr.org/2026/11/30/nx-s1-6054091/baaja-permitting-reform-bill-controversy",
                        "Unpacking BAAJA, the permitting reform bill that both sides say will reshape the U.S."),
                story("comment", "https://www.theguardian.com/commentisfree/2026/nov/30/congress-should-move",
                        "Congress should move faster"),
                story("outkick", "https://www.example.com/outkick-sports/congress-debates",
                        "Congress debates the bill"),
                story("court", "https://www.cnn.com/2026/11/30/us/court-delays-hearing",
                        "A court delays the hearing"),
                story("party", "https://www.example.com/us-news/party-rally",
                        "The party announces a rally")), false, false));
        assertThat(headlines()).containsExactlyInAnyOrder(
                "These identical twins are making history, with one replacing the other in Congress",
                "What does a Senate majority leader actually do anyway?",
                "The Supreme Court case that could change America's gun laws",
                "An ally could soon assume a watchdog role",
                "Dems' coming border war",
                "Ketanji Brown Jackson shockingly grills pro-immigration plaintiffs in Supreme Court green card case",
                "School board adopts a budget");
        for (String dropped : List.of(
                "pokemon", "abc-football", "bbc", "cypriot", "encryption", "opinion", "howto",
                "congressional", "permitting", "comment", "outkick", "court", "party")) {
            assertThat(observationsFor(dropped)).as(dropped).isZero();
        }
    }

    @Test
    void sectionFeedDropsAnAxiosLocalDeskPath() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("axios-local",
                        "https://www.axios.com/local/salt-lake-city/2026/12/17/salt-lake-median-mortgage-doubles-interest-rates",
                        "Salt Lake mortgage rates likely to stay high in 2027"),
                story("kept", "https://www.axios.com/2026/12/16/politics/senate-vote",
                        "Senate passes the bill")), true, false));
        assertThat(headlines()).containsExactly("Senate passes the bill");
        assertThat(observationsFor("axios-local")).isZero();
    }

    @Test
    void sectionFeedDropsASpanishDeskPath() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("spanish",
                        "https://www.nytimes.com/es/2026/12/16/espanol/negocios/estreno-avengers-dune.html",
                        "Los estrenos de Avengers y Dune ilusionan a la economia de Hollywood"),
                story("kept", "https://www.nytimes.com/2026/12/16/us/politics/senate-vote.html",
                        "Senate passes the bill")), true, false));
        assertThat(headlines()).containsExactly("Senate passes the bill");
        assertThat(observationsFor("spanish")).isZero();
    }

    @Test
    void sectionFeedSkipsTheSignalAndStillDropsSportsAndOpinion() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("fish", "https://www.nytimes.com/2026/11/28/us/dead-fish-mystery-seattle.html",
                        "This Seattle Engineering Marvel Hid a Mystery: Pyramids of Dead Fish"),
                story("sports", "https://www.nytimes.com/2026/11/30/us/politics/game.html",
                        "The quarterback visits the Capitol"),
                story("opinion", "https://www.nytimes.com/2026/11/30/opinion/note.html",
                        "Congress should move faster")), true, false));
        assertThat(headlines()).containsExactly(
                "This Seattle Engineering Marvel Hid a Mystery: Pyramids of Dead Fish");
        assertThat(observationsFor("sports")).isZero();
        assertThat(observationsFor("opinion")).isZero();
    }

    @Test
    void politicsPathRequiresAPoliticsSegment() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        box.writer.apply(scoped(ticket, run, List.of(
                story("kept", "https://www.cnn.com/2026/11/30/politics/leaders-gather",
                        "Leaders gather downtown"),
                story("world", "https://www.cnn.com/2026/11/30/world/congress-bill",
                        "Congress passes the bill"),
                story("cypriot", "https://www.cnn.com/2026/11/30/world/cypriot-president",
                        "Cypriot president arrives for talks"),
                story("court", "https://www.cnn.com/2026/11/30/us/court-delays-hearing",
                        "A court delays the hearing"),
                story("football", "https://www.cnn.com/2026/11/30/politics/nfl-game",
                        "A quarterback throws a touchdown"),
                story("opinion", "https://www.cnn.com/2026/11/30/politics/opinion/note",
                        "Leaders gather downtown again")), false, true));
        assertThat(headlines()).containsExactly("Leaders gather downtown");
        for (String dropped : List.of("world", "cypriot", "court", "football", "opinion")) {
            assertThat(observationsFor(dropped)).as(dropped).isZero();
        }
    }

    @Test
    void politicsScopeDropsTheCityCouncilFixture() {
        SourceSpec source = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        source.setPoliticsScope(true);
        reconcileAndRun(source);
        assertThat(count("ingest.fact_article")).isZero();
        assertThat(count("ingest.fact_article_observation")).isZero();
        assertThat(runStatus()).isEqualTo("SUCCEEDED");
    }

    @Test
    void trackingParametersAndHostFormsCollapseToOneArticle() {
        LeaseTicket ticket = acquire("worker-a");
        long run = box.writer.openRun(ticket);
        String[] same = {
                "https://example.com/story?utm_source=newsletter",
                "http://www.example.com/story/?smid=tw&utm_medium=social",
                "https://EXAMPLE.com/story/index.html?intcmp=hero",
                "https://example.com/story/?at_medium=email&at_campaign=fall#section",
                "https://www.example.com/story?fbclid=1&gclid=2&mc_cid=3&mc_eid=4",
                "https://example.com/story/index.html/"
        };
        List<PreparedItem> items = new ArrayList<>();
        for (int i = 0; i < same.length; i++) {
            items.add(story("same-" + i, same[i], "Shared"));
        }
        items.add(story("id-1", "https://example.com/story?id=1", "First id"));
        items.add(story("id-2", "https://example.com/story?id=2", "Second id"));
        box.writer.apply(page(ticket, run, items, "e-canon"));
        assertThat(box.jdbc.queryForList(
                "SELECT canonical_url FROM ingest.dim_article ORDER BY canonical_url", String.class))
                .containsExactly(
                        "https://example.com/story",
                        "https://example.com/story?id=1",
                        "https://example.com/story?id=2");
        assertThat(count("ingest.fact_article")).isEqualTo(3);
    }

    @Test
    void abcPublisherKeepsItsHostAndLeavesEspnUnmatched() {
        box.close();
        SourceSpec source = new SourceSpec();
        source.setCode("abc");
        source.setPublisherCode("abc");
        source.setPublisherName("ABC News");
        source.setDomains(new ArrayList<>(List.of("abcnews.go.com")));
        source.setKind("RSS");
        source.setEndpoint("https://abcnews.go.com/unused");
        source.setApproved(true);
        IngestSettings settings = new IngestSettings();
        settings.setSources(new ArrayList<>(List.of(source)));
        box = IngestTestBox.open(settings);
        box.reconciler.reconcile();
        assertThat(box.jdbc.queryForList(
                "SELECT domain FROM ingest.dim_publisher_domain WHERE publisher_code = 'abc'", String.class))
                .containsExactly("abcnews.go.com");
        LeaseTicket ticket = box.leases.acquire("abc", "worker", Duration.ofMinutes(5)).orElseThrow();
        long run = box.writer.openRun(ticket);
        box.writer.apply(new PreparedPage(
                "abc", "abc", run, ticket.holder(), ticket.generation(),
                null, null, null, null, List.of(
                        story("abc", "https://abcnews.go.com/Politics/senate-vote", "Senate passes the bill"),
                        story("espn", "https://espn.go.com/nfl/story", "Quarterback throws a touchdown")),
                null, null, null, false, false, false));
        assertThat(canonicalFor("Senate passes the bill"))
                .isEqualTo("https://abcnews.go.com/Politics/senate-vote");
        assertThat(canonicalFor("Quarterback throws a touchdown")).isNull();
    }

    @Test
    void endpointChangeClearsCheckpointValidators() {
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        ScriptedFetch fetch = new ScriptedFetch();
        fetch.ok("etag-old", "Mon, 01 Jun 2024 00:00:00 GMT");
        IngestPipeline pipeline = openFetched(source, fetch, new ArrayList<>(), null);
        pipeline.runOne("wire");
        assertThat(runStatus()).isEqualTo("SUCCEEDED");
        box.jdbc.update("""
                UPDATE ingest.ops_source_checkpoint
                SET archive_url = 'https://news.example/old-archive'
                WHERE source_code = 'wire'
                """);
        source.setEndpoint("https://news.example/politics.xml");
        box.reconciler.reconcile();
        assertThat(checkpoint("etag")).isNull();
        assertThat(checkpoint("last_modified")).isNull();
        assertThat(checkpoint("archive_url")).isNull();
        fetch.ok("etag-new", "Tue, 02 Jun 2024 00:00:00 GMT");
        pipeline.runOne("wire");
        assertThat(fetch.etags).containsExactly(null, null);
        assertThat(fetch.modified).containsExactly(null, null);
        assertThat(checkpoint("etag")).isEqualTo("etag-new");
        assertThat(runStatus()).isEqualTo("SUCCEEDED");
    }

    @Test
    void serviceUnavailableThenSuccessAppliesOnce() {
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        List<Duration> sleeps = new ArrayList<>();
        ScriptedFetch fetch = new ScriptedFetch();
        fetch.status(503, null);
        fetch.ok(null, null);
        IngestPipeline pipeline = openFetched(source, fetch, sleeps, null);
        pipeline.runOne("wire");
        assertThat(fetch.calls).isEqualTo(2);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(1));
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(runStatus()).isEqualTo("SUCCEEDED");
        assertThat(pipeline.dueSourceCodes()).contains("wire");
    }

    @Test
    void exhaustedServiceUnavailableStaysDue() {
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        List<Duration> sleeps = new ArrayList<>();
        ScriptedFetch fetch = new ScriptedFetch();
        for (int i = 0; i < 4; i++) {
            fetch.status(503, null);
        }
        IngestPipeline pipeline = openFetched(source, fetch, sleeps, null);
        pipeline.runOne("wire");
        assertThat(fetch.calls).isEqualTo(4);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
        assertThat(count("ingest.fact_article")).isZero();
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(pipeline.dueSourceCodes()).contains("wire");
    }

    @Test
    void blankEndpointClosesTheRunFailed() {
        SourceSpec source = spec("wire", "Example", " ");
        source.setKind("RSS");
        ScriptedFetch fetch = new ScriptedFetch();
        IngestPipeline pipeline = openFetched(source, fetch, new ArrayList<>(), null);
        pipeline.runOne("wire");
        assertThat(fetch.calls).isZero();
        assertThat(runStatus()).isEqualTo("FAILED");
    }

    @Test
    void clientErrorIsNotRetried() {
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        List<Duration> sleeps = new ArrayList<>();
        ScriptedFetch fetch = new ScriptedFetch();
        fetch.status(404, null);
        IngestPipeline pipeline = openFetched(source, fetch, sleeps, null);
        pipeline.runOne("wire");
        assertThat(fetch.calls).isEqualTo(1);
        assertThat(sleeps).isEmpty();
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(pipeline.dueSourceCodes()).contains("wire");
    }

    @Test
    void rateLimitSkipsTheNextPollInsideTheBackoffWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T18:00:00Z"));
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        List<Duration> sleeps = new ArrayList<>();
        ScriptedFetch fetch = new ScriptedFetch();
        for (int i = 0; i < 4; i++) {
            fetch.status(429, "120");
        }
        IngestPipeline pipeline = openFetched(source, fetch, sleeps, clock);
        pipeline.runOne("wire");
        assertThat(fetch.calls).isEqualTo(4);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(pipeline.dueSourceCodes()).doesNotContain("wire");
        clock.advance(Duration.ofSeconds(119));
        assertThat(pipeline.dueSourceCodes()).doesNotContain("wire");
        clock.advance(Duration.ofSeconds(1));
        assertThat(pipeline.dueSourceCodes()).contains("wire");
    }

    @Test
    void missingRetryAfterWaitsFifteenMinutes() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T18:00:00Z"));
        SourceSpec source = spec("wire", "Example", "https://news.example/feed.xml");
        source.setKind("RSS");
        ScriptedFetch fetch = new ScriptedFetch();
        for (int i = 0; i < 4; i++) {
            fetch.status(429, null);
        }
        IngestPipeline pipeline = openFetched(source, fetch, new ArrayList<>(), clock);
        pipeline.runOne("wire");
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(pipeline.dueSourceCodes()).doesNotContain("wire");
        clock.advance(Duration.ofMinutes(14));
        assertThat(pipeline.dueSourceCodes()).doesNotContain("wire");
        clock.advance(Duration.ofMinutes(1));
        assertThat(pipeline.dueSourceCodes()).contains("wire");
    }

    @Test
    void minIntervalSkipsARecentSuccessAndFailuresStayDue() {
        SourceSpec source = spec("wire", "Example", "classpath:ingest/fixtures/briefing.json");
        reconcileAndRun(source);
        assertThat(box.pipeline.dueSourceCodes()).contains("wire");
        source.setMinInterval(Duration.ofHours(1));
        assertThat(box.pipeline.dueSourceCodes()).doesNotContain("wire");
        box.jdbc.update("""
                UPDATE ingest.fact_ingestion_run SET status = 'FAILED' WHERE status = 'SUCCEEDED'
                """);
        assertThat(box.pipeline.dueSourceCodes()).contains("wire");
    }

    private void applyRacing(LeaseTicket ticket, long run, CyclicBarrier barrier, AtomicReference<Throwable> error) {
        try {
            barrier.await();
            PreparedPage document = page(ticket, run, List.of(item("race", HEADLINE)), "etag-race");
            try {
                box.writer.apply(document);
            } catch (DataIntegrityViolationException ex) {
                box.writer.apply(document);
            }
        } catch (Throwable thrown) {
            error.set(thrown);
        }
    }

    private LeaseTicket acquire(String holder) {
        return box.leases.acquire("wire", holder, Duration.ofMinutes(5)).orElseThrow();
    }

    private void seedSource(String code, Instant grantExpires) {
        Instant now = Instant.now();
        Integer publishers = box.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.dim_publisher WHERE publisher_code = 'example'", Integer.class);
        if (publishers == null || publishers == 0) {
            box.jdbc.update("""
                    INSERT INTO ingest.dim_publisher (
                        publisher_code, name, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('example', 'Example', TRUE, ?, ?, ?, 'ingest', 'ingest', 1)
                    """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
            box.jdbc.update("""
                    INSERT INTO ingest.dim_publisher_domain (
                        publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES ('example', 'example.com', ?, ?, 'ingest', 'ingest', 1)
                    """, SqlTime.ts(now), SqlTime.ts(now));
            box.jdbc.update("""
                    INSERT INTO ingest.dim_permission (
                        publisher_code, expires_at, is_current, valid_from,
                        inserted_at, updated_at, inserted_by, updated_by, record_version)
                    VALUES (NULL, NULL, TRUE, ?, ?, ?, 'ingest', 'ingest', 1)
                    """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        }
        box.jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, endpoint, approved, reviewed_at, enabled, is_current,
                    valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'example', 'FIXTURE', 'classpath:ingest/fixtures/briefing.json',
                    TRUE, ?, TRUE, TRUE, ?, ?, ?, 'ingest', 'ingest', 1)
                """, code, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES (?, NULL, NULL, 0, ?, ?, 'ingest', 'ingest', NULL, 1)
                """, code, SqlTime.ts(now), SqlTime.ts(now));
        if (grantExpires != null) {
            insertPermission(grantExpires);
        }
    }

    private long insertPermission(Instant expiresAt) {
        Instant now = Instant.now();
        box.jdbc.update("""
                INSERT INTO ingest.dim_permission (
                    publisher_code, expires_at, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('example', ?, TRUE, ?, ?, ?, 'ingest', 'ingest', 1)
                """, SqlTime.ts(expiresAt), SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        return box.jdbc.queryForObject("""
                SELECT MAX(permission_key) FROM ingest.dim_permission WHERE publisher_code = 'example'
                """, Long.class);
    }

    private PreparedItem item(String dedup, String headline) {
        return new PreparedItem(
                dedup, "https://example.com/" + dedup, headline, "lede", null, null, null,
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
    }

    private PreparedItem textItem(String dedup, String headline) {
        return new PreparedItem(
                dedup, "https://example.com/" + dedup, headline, "lede",
                "https://example.com/images/" + dedup + ".jpg", "Ada Lovelace", "Full body.",
                Instant.parse("2024-06-01T15:00:00Z"), Instant.parse("2024-06-01T15:00:00Z"), null);
    }

    private PreparedPage page(LeaseTicket ticket, long run, List<PreparedItem> items, String etag) {
        return page(ticket, run, items, etag, null, null, null);
    }

    private PreparedPage page(LeaseTicket ticket, long run, List<PreparedItem> items, String etag,
                              List<String> permitted, String requireHost, String requirePath) {
        Long permission = box.jdbc.queryForObject("""
                SELECT permission_key FROM ingest.dim_permission
                WHERE publisher_code IS NULL AND is_current = TRUE
                """, Long.class);
        return page(ticket, run, permission, items, etag, permitted, requireHost, requirePath);
    }

    private PreparedPage page(LeaseTicket ticket, long run, Long permission, List<PreparedItem> items, String etag) {
        return page(ticket, run, permission, items, etag, null, null, null);
    }

    private PreparedPage page(LeaseTicket ticket, long run, Long permission, List<PreparedItem> items, String etag,
                              List<String> permitted, String requireHost, String requirePath) {
        return new PreparedPage(
                ticket.sourceCode(), "example", run, ticket.holder(), ticket.generation(),
                permission, etag, null, null, items, permitted, requireHost, requirePath,
                false, false, false);
    }

    private void reconcileAndRun(SourceSpec source) {
        box.close();
        IngestSettings settings = new IngestSettings();
        settings.setSources(new ArrayList<>(List.of(source)));
        box = IngestTestBox.open(settings);
        box.reconciler.reconcile();
        box.pipeline.runOne(source.getCode());
    }

    private void assertStoredText(String headline, String excerpt, String imageUrl, String byline, String body) {
        String[] stored = box.jdbc.queryForObject("""
                SELECT excerpt, image_url, byline, body
                FROM ingest.fact_article WHERE headline = ?
                """,
                (rs, row) -> new String[] {
                    rs.getString("excerpt"),
                    rs.getString("image_url"),
                    rs.getString("byline"),
                    rs.getString("body")
                },
                headline);
        assertThat(stored).containsExactly(excerpt, imageUrl, byline, body);
    }

    private int count(String table) {
        Integer count = box.jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private int currentRows(String table) {
        Integer count = box.jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE is_current = TRUE", Integer.class);
        return count == null ? 0 : count;
    }

    private int updateAudits() {
        Integer count = box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_row_audit WHERE action = 'UPDATE'
                """, Integer.class);
        return count == null ? 0 : count;
    }

    private static SourceSpec spec(String code, String name, String endpoint) {
        SourceSpec spec = new SourceSpec();
        spec.setCode(code);
        spec.setPublisherCode("example");
        spec.setPublisherName(name);
        spec.setDomains(new ArrayList<>(List.of("example.com")));
        spec.setKind("FIXTURE");
        spec.setEndpoint(endpoint);
        spec.setApproved(true);
        return spec;
    }

    private PreparedPage scoped(LeaseTicket ticket, long run, List<PreparedItem> items,
                                boolean sectionFeed, boolean politicsPath) {
        Long permission = box.jdbc.queryForObject("""
                SELECT permission_key FROM ingest.dim_permission
                WHERE publisher_code IS NULL AND is_current = TRUE
                """, Long.class);
        return new PreparedPage(
                ticket.sourceCode(), "example", run, ticket.holder(), ticket.generation(),
                permission, null, null, null, items, null, null, null,
                true, sectionFeed, politicsPath);
    }

    private static PreparedItem story(String dedup, String url, String headline) {
        return storyAt(dedup, url, headline, "2026-11-30T15:00:00Z");
    }

    private static PreparedItem storyAt(String dedup, String url, String headline, String published) {
        Instant at = Instant.parse(published);
        return new PreparedItem(dedup, url, headline, null, null, null, null, at, at, null);
    }

    private List<String> headlines() {
        return box.jdbc.queryForList("SELECT headline FROM ingest.fact_article", String.class);
    }

    private int observationsFor(String dedup) {
        Integer count = box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article_observation WHERE dedup_key = ?
                """, Integer.class, dedup);
        return count == null ? 0 : count;
    }

    private String canonicalFor(String headline) {
        return box.jdbc.queryForObject("""
                SELECT a.canonical_url
                FROM ingest.dim_article a
                JOIN ingest.fact_article f ON f.article_key = a.article_key
                WHERE f.headline = ?
                """, String.class, headline);
    }

    private String runStatus() {
        return box.jdbc.queryForObject("""
                SELECT status FROM ingest.fact_ingestion_run
                ORDER BY run_key DESC
                FETCH FIRST 1 ROW ONLY
                """, String.class);
    }

    private String checkpoint(String column) {
        return box.jdbc.queryForObject(
                "SELECT " + column + " FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'",
                String.class);
    }

    private IngestPipeline openFetched(SourceSpec source, ScriptedFetch fetch, List<Duration> sleeps, Clock clock) {
        box.close();
        IngestSettings settings = new IngestSettings();
        settings.setSources(new ArrayList<>(List.of(source)));
        box = IngestTestBox.open(settings);
        box.reconciler.reconcile();
        IngestPipeline pipeline = new IngestPipeline(
                settings, box.jdbc, box.leases, box.writer, box.raw, fetch,
                new RssFeedParser(), new AtomFeedParser(), new NewsSitemapParser(), new FixtureParser());
        pipeline.setSleeper(delay -> {
            if (sleeps != null) {
                sleeps.add(delay);
            }
        });
        if (clock != null) {
            pipeline.setClock(clock);
        }
        return pipeline;
    }

    private static byte[] rss(String link, String title) {
        return """
                <rss><channel><item>
                  <guid>item-1</guid>
                  <link>%s</link>
                  <title>%s</title>
                  <pubDate>Sat, 01 Jun 2024 12:00:00 GMT</pubDate>
                </item></channel></rss>
                """.formatted(link, title).getBytes(StandardCharsets.UTF_8);
    }

    private static final class ScriptedFetch extends HttpsFetchClient {
        private final Queue<FetchResponse> script = new ArrayDeque<>();
        private final List<String> etags = new ArrayList<>();
        private final List<String> modified = new ArrayList<>();
        private int calls;

        private ScriptedFetch() {
            super(host -> List.of(), (uri, etag, lastModified, headers) -> {
                throw new IOException("unused");
            });
        }

        private void ok(String etag, String lastModified) {
            script.add(new FetchResponse(
                    200, rss("https://example.com/city-council", "Council adopts the budget"),
                    etag, lastModified, "https://news.example/feed.xml"));
        }

        private void status(int code, String retryAfter) {
            script.add(new FetchResponse(
                    code, new byte[0], null, null, "https://news.example/feed.xml", retryAfter));
        }

        @Override
        public FetchResponse get(String url, String etag, String lastModified, Map<String, String> headers) {
            calls++;
            etags.add(etag);
            modified.add(lastModified);
            if (script.isEmpty()) {
                throw new IngestFetchException("empty-script");
            }
            return script.remove();
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration delay) {
            now = now.plus(delay);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
