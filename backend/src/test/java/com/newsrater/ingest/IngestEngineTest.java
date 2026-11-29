package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.newsrater.ingest.IngestSettings.SourceSpec;
import com.newsrater.ingest.fetch.FixtureParser;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
                other, null, null, null, List.of(different), null, null, null));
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
                .isEqualTo("https://www.example.com/news-release/harbor");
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
                permission, etag, null, null, items, permitted, requireHost, requirePath);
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
}
