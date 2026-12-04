package com.newsrater.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * In-memory reset coverage. This class does not open {@code backend/data/newsrater}.
 */
class NewsDataResetTest {

    private static final Path OPERATOR_BACKUPS =
            Path.of("/Users/nick/Desktop/git/news-rater/backend/data/backups");

    @TempDir
    Path dir;

    private IngestTestBox box;
    private String url;
    private Set<String> backupsBefore = Set.of();

    @BeforeEach
    void setUp() throws IOException {
        backupsBefore = backupNames();
        box = IngestTestBox.open();
        url = ((DriverManagerDataSource) box.dataSource).getUrl();
        assertThat(url).startsWith("jdbc:h2:mem:");
        seed();
    }

    @AfterEach
    void tearDown() throws IOException {
        if (box != null) {
            box.close();
        }
        assertThat(backupNames()).isEqualTo(backupsBefore);
    }

    @Test
    void dryRunPrintsCountsAndDeletesNothing() {
        assertThat(NewsDataReset.class.getAnnotations()).isEmpty();
        assertThat(NewsDataReset.class.getInterfaces()).isEmpty();
        assertThat(NewsDataReset.DEFAULT_JDBC_URL)
                .isEqualTo("jdbc:h2:file:./data/newsrater;IFEXISTS=TRUE");

        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.runInMemory(url, dir))
                .withFailMessage(reset.lastError())
                .isZero();
        assertThat(reset.lastOutput()).contains(
                "jdbc=" + url,
                "public.fact_article=1",
                "public.dim_story=1",
                "ingest.dim_article=1",
                "ingest.fact_article=1",
                "ingest.bridge_article_source=1",
                "ingest.fact_article_observation=1",
                "ingest.fact_row_audit=1",
                "ingest.fact_ingestion_run=1",
                "ingest.raw_payload=1",
                "lean.sample=1",
                "lean.sample_article=1",
                "lean.review=1",
                "lean.adjudication=1",
                "lean.proposal=1",
                "cluster.fact_membership=1",
                "cluster.fact_briefing=1",
                "cluster.fact_audit=1",
                "cluster.fact_posting=1",
                "cluster.fact_feature=1",
                "cluster.fact_run=1",
                "cluster.dim_event=1",
                "mode=dry-run");
        assertThat(reset.lastOutput()).doesNotContain("AUTO_SERVER");
        assertStoryStillThere();

        NewsDataReset confirmOnly = new NewsDataReset();
        assertThat(confirmOnly.runInMemory(url, dir, "--confirm", NewsDataReset.CONFIRM))
                .withFailMessage(confirmOnly.lastError())
                .isZero();
        assertThat(confirmOnly.lastOutput()).contains("mode=dry-run");
        assertStoryStillThere();
        assertThat(sqlFiles(dir)).isEmpty();
    }

    @Test
    void executeWithoutConfirmPrintsDryRunAndExitsNonZero() {
        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.runInMemory(url, dir, "--execute")).isEqualTo(1);
        assertThat(reset.lastError()).contains(NewsDataReset.CONFIRM);
        assertThat(reset.lastOutput()).contains("public.fact_article=1", "mode=dry-run");
        assertStoryStillThere();

        NewsDataReset wrong = new NewsDataReset();
        assertThat(wrong.runInMemory(url, dir, "--execute", "--confirm", "reset-news-data")).isEqualTo(1);
        assertThat(wrong.lastOutput()).contains("mode=dry-run");
        assertStoryStillThere();
        assertThat(sqlFiles(dir)).isEmpty();
    }

    @Test
    void confirmedExecuteRemovesStoriesAndIngestArticlesAndKeepsTheLease() throws IOException {
        int dates = count("dim_date");
        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.runInMemory(url, dir, "--execute", "--confirm", NewsDataReset.CONFIRM))
                .withFailMessage(reset.lastError() + "\n" + reset.lastOutput())
                .isZero();
        assertThat(reset.lastOutput()).contains(
                "public.dim_story=1",
                "ingest.fact_article=1",
                "mode=execute");

        Path backup = Path.of(line(reset.lastOutput(), "backup"));
        assertThat(backup).isRegularFile();
        assertThat(backup.getFileName().toString()).startsWith("newsrater-").endsWith(".sql");
        assertThat(backup.toAbsolutePath().normalize().getParent())
                .isEqualTo(dir.toAbsolutePath().normalize());
        assertThat(Files.readString(backup)).contains("Harbor vote");

        assertThat(count("public.fact_article")).isZero();
        assertThat(count("public.dim_story")).isZero();
        assertThat(count("ingest.dim_article")).isZero();
        assertThat(count("ingest.fact_article")).isZero();
        assertThat(count("ingest.bridge_article_source")).isZero();
        assertThat(count("ingest.fact_article_observation")).isZero();
        assertThat(count("ingest.fact_row_audit")).isZero();
        assertThat(count("ingest.fact_ingestion_run")).isZero();
        assertThat(count("ingest.raw_payload")).isZero();
        assertThat(count("lean.sample")).isZero();
        assertThat(count("lean.sample_article")).isZero();
        assertThat(count("lean.review")).isZero();
        assertThat(count("lean.adjudication")).isZero();
        assertThat(count("lean.proposal")).isZero();
        assertThat(count("cluster.fact_membership")).isZero();
        assertThat(count("cluster.fact_briefing")).isZero();
        assertThat(count("cluster.fact_audit")).isZero();
        assertThat(count("cluster.fact_posting")).isZero();
        assertThat(count("cluster.fact_feature")).isZero();
        assertThat(count("cluster.fact_run")).isZero();
        assertThat(count("cluster.dim_event")).isZero();

        assertThat(count("dim_outlet")).isEqualTo(1);
        assertThat(count("dim_date")).isEqualTo(dates);
        assertThat(count("ingest.dim_publisher")).isEqualTo(1);
        assertThat(count("ingest.dim_publisher_domain")).isEqualTo(1);
        assertThat(count("ingest.dim_source")).isEqualTo(1);
        assertThat(count("ingest.dim_permission")).isEqualTo(1);
        assertThat(count("ingest.ops_source_lease")).isEqualTo(1);
        assertThat(count("ingest.ops_source_checkpoint")).isEqualTo(1);
        assertThat(text("SELECT domain FROM dim_outlet")).isEqualTo("example.com");
        assertThat(text("SELECT source_code FROM ingest.dim_source")).isEqualTo("wire");
        assertThat(text("SELECT endpoint FROM ingest.dim_source WHERE source_code = 'wire'"))
                .isEqualTo("classpath:ingest/fixtures/briefing.json");
        assertThat(text("SELECT holder FROM ingest.ops_source_lease WHERE source_code = 'wire'")).isNull();
        assertThat(text("SELECT CAST(lease_until AS VARCHAR) FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isNull();
        assertThat(longOrNull("SELECT run_key FROM ingest.ops_source_lease WHERE source_code = 'wire'")).isNull();
        assertThat(longOrNull("SELECT lease_generation FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isEqualTo(4L);
        assertThat(text("SELECT etag FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'")).isNull();
        assertThat(text("SELECT last_modified FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'")).isNull();
        assertThat(text("SELECT archive_url FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'")).isNull();
        assertThat(longOrNull("SELECT run_key FROM ingest.ops_source_checkpoint WHERE source_code = 'wire'")).isNull();
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.SCHEMATA
                WHERE SCHEMA_NAME IN ('PUBLIC', 'INGEST', 'LEAN', 'CLUSTER')
                """, Integer.class)).isEqualTo(4);
        assertThat(box.jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE UPPER(TABLE_NAME) = 'FLYWAY_SCHEMA_HISTORY'
                """, Integer.class)).isEqualTo(1);

        box.pipeline.runOne("wire");
        assertThat(longOrNull("SELECT lease_generation FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isEqualTo(5L);
        assertThat(count("ingest.ops_source_lease")).isEqualTo(1);
        assertThat(text("SELECT holder FROM ingest.ops_source_lease WHERE source_code = 'wire'")).isNull();
        assertThat(longOrNull("SELECT run_key FROM ingest.ops_source_lease WHERE source_code = 'wire'")).isNotNull();
        assertThat(box.jdbc.queryForObject(
                "SELECT status FROM ingest.fact_ingestion_run", String.class)).isEqualTo("SUCCEEDED");
        assertThat(box.jdbc.queryForList(
                "SELECT headline FROM ingest.fact_article ORDER BY headline", String.class))
                .containsExactly("Council adopts the budget", "River crests downtown");
    }

    @Test
    void secondExecuteIsSafe() throws IOException {
        NewsDataReset first = new NewsDataReset();
        assertThat(first.runInMemory(url, dir, "--execute", "--confirm", NewsDataReset.CONFIRM))
                .withFailMessage(first.lastError())
                .isZero();
        assertThat(Files.readString(Path.of(line(first.lastOutput(), "backup")))).contains("Harbor vote");

        NewsDataReset second = new NewsDataReset();
        assertThat(second.runInMemory(url, dir, "--execute", "--confirm", NewsDataReset.CONFIRM))
                .withFailMessage(second.lastError())
                .isZero();
        assertThat(second.lastOutput()).contains("public.dim_story=0", "ingest.fact_article=0", "mode=execute");
        assertThat(Files.readString(Path.of(line(second.lastOutput(), "backup")))).doesNotContain("Harbor vote");

        assertThat(count("public.dim_story")).isZero();
        assertThat(count("public.fact_article")).isZero();
        assertThat(count("ingest.fact_article")).isZero();
        assertThat(count("ingest.fact_ingestion_run")).isZero();
        assertThat(count("dim_outlet")).isEqualTo(1);
        assertThat(count("ingest.dim_source")).isEqualTo(1);
        assertThat(count("ingest.ops_source_lease")).isEqualTo(1);
        assertThat(longOrNull("SELECT lease_generation FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isEqualTo(4L);
        assertThat(text("SELECT holder FROM ingest.ops_source_lease WHERE source_code = 'wire'")).isNull();
        assertThat(sqlFiles(dir)).hasSize(2);
    }

    @Test
    void autoServerIsRefused() throws IOException {
        Path parent = dir.resolve("absent");
        Files.createDirectories(parent);
        Path db = parent.resolve("newsrater");
        String refused = "jdbc:h2:file:" + db.toAbsolutePath() + ";AUTO_SERVER=TRUE;IFEXISTS=TRUE";
        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.run(new String[] {"--db", refused})).isEqualTo(1);
        assertThat(reset.lastError()).contains("AUTO_SERVER");
        assertThat(reset.lastOutput()).isEmpty();
        try (var files = Files.list(parent)) {
            assertThat(files.toList()).isEmpty();
        }

        NewsDataReset memory = new NewsDataReset();
        assertThat(memory.runInMemory("jdbc:h2:mem:unused;AUTO_SERVER=TRUE", dir)).isEqualTo(1);
        assertThat(memory.lastError()).contains("AUTO_SERVER");
        assertThat(memory.lastOutput()).isEmpty();
        assertStoryStillThere();
    }

    @Test
    void fileUrlWithoutIfExistsIsRefusedBeforeAFileIsCreated() throws IOException {
        Path parent = dir.resolve("create-me");
        Files.createDirectories(parent);
        Path db = parent.resolve("newsrater");
        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.run(new String[] {"--db", "jdbc:h2:file:" + db.toAbsolutePath()})).isEqualTo(1);
        assertThat(reset.lastError()).contains("IFEXISTS");
        assertThat(reset.lastOutput()).isEmpty();
        try (var files = Files.list(parent)) {
            assertThat(files.toList()).isEmpty();
        }

        NewsDataReset memoryOnOperatorEntry = new NewsDataReset();
        assertThat(memoryOnOperatorEntry.run(new String[] {"--db", url})).isEqualTo(1);
        assertThat(memoryOnOperatorEntry.lastError()).contains("jdbc:h2:file:");
        assertThat(memoryOnOperatorEntry.lastOutput()).isEmpty();

        NewsDataReset fileOnTestEntry = new NewsDataReset();
        String fileUrl = "jdbc:h2:file:" + db.toAbsolutePath() + ";IFEXISTS=TRUE";
        assertThat(fileOnTestEntry.runInMemory(fileUrl, dir)).isEqualTo(1);
        assertThat(fileOnTestEntry.lastError()).contains("jdbc:h2:mem:");
        assertThat(Files.exists(Path.of(db.toString() + ".mv.db"))).isFalse();
        assertStoryStillThere();
    }

    @Test
    void failedBackupDeletesNothing() throws IOException {
        Path blocked = dir.resolve("blocked");
        Files.writeString(blocked, "nope");
        NewsDataReset reset = new NewsDataReset();
        assertThat(reset.runInMemory(
                url, blocked.resolve("backups"), "--execute", "--confirm", NewsDataReset.CONFIRM))
                .isEqualTo(2);
        assertThat(reset.lastError()).isNotBlank();
        assertThat(reset.lastOutput()).contains("mode=dry-run");
        assertStoryStillThere();
        assertThat(sqlFiles(dir)).isEmpty();
    }

    private void assertStoryStillThere() {
        assertThat(count("public.dim_story")).isEqualTo(1);
        assertThat(count("public.fact_article")).isEqualTo(1);
        assertThat(count("ingest.fact_article")).isEqualTo(1);
        assertThat(count("ingest.ops_source_lease")).isEqualTo(1);
        assertThat(text("SELECT holder FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isEqualTo("busy");
        assertThat(longOrNull("SELECT run_key FROM ingest.ops_source_lease WHERE source_code = 'wire'"))
                .isNotNull();
    }

    private void seed() {
        Instant now = Instant.now();
        box.jdbc.update("""
                INSERT INTO ingest.dim_publisher (
                    publisher_code, name, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('example', 'Example', TRUE, ?, ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('example', 'example.com', ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.dim_permission (
                    publisher_code, expires_at, is_current, valid_from,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (NULL, NULL, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.dim_source (
                    source_code, publisher_code, kind, endpoint, approved, reviewed_at, enabled, is_current,
                    valid_from, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('wire', 'example', 'FIXTURE', 'classpath:ingest/fixtures/briefing.json',
                    TRUE, ?, TRUE, TRUE, ?, ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.fact_ingestion_run (
                    source_code, status, started_at, finished_at,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('wire', 'SUCCEEDED', ?, ?, ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now));
        long runKey = box.jdbc.queryForObject(
                "SELECT run_key FROM ingest.fact_ingestion_run WHERE source_code = 'wire'", Long.class);
        box.jdbc.update("""
                INSERT INTO ingest.ops_source_lease (
                    source_code, holder, lease_until, lease_generation,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES ('wire', 'busy', ?, 4, ?, ?, 'test', 'test', ?, 1)
                """, SqlTime.ts(Instant.parse("2099-01-01T00:00:00Z")), SqlTime.ts(now), SqlTime.ts(now), runKey);
        box.jdbc.update("""
                INSERT INTO ingest.ops_source_checkpoint (
                    source_code, etag, last_modified, archive_url, fence_generation, run_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('wire', 'etag-old', 'Mon, 01 Jun 2024 15:00:00 GMT', 'https://example.com/archive.xml',
                    4, ?, ?, ?, 'test', 'test', 1)
                """, runKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.dim_article (
                    publisher_code, canonical_url,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('example', 'https://example.com/city-council', ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now));
        long articleKey = box.jdbc.queryForObject(
                "SELECT article_key FROM ingest.dim_article WHERE canonical_url = 'https://example.com/city-council'",
                Long.class);
        box.jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES (?, 'example', 'Council adopts the budget', 20240601, ?, ?, 'test', 'test', ?, 1)
                """, articleKey, SqlTime.ts(now), SqlTime.ts(now), runKey);
        box.jdbc.update("""
                INSERT INTO ingest.bridge_article_source (
                    source_code, dedup_key, article_key, last_seen,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES ('wire', 'story-1', ?, ?, ?, ?, 'test', 'test', ?, 1)
                """, articleKey, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now), runKey);
        box.jdbc.update("""
                INSERT INTO ingest.fact_article_observation (
                    run_key, dedup_key, outcome,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'story-1', 'UPDATED', ?, ?, 'test', 'test', 1)
                """, runKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO ingest.fact_row_audit (
                    table_name, row_key, action, field_name, occurred_at, actor, run_key, source_code)
                VALUES ('ingest.fact_article', ?, 'INSERT', 'headline', ?, 'test', ?, 'wire')
                """, articleKey, SqlTime.ts(now), runKey);
        box.jdbc.update("""
                INSERT INTO ingest.raw_payload (
                    source_code, body, expires_at,
                    inserted_at, updated_at, inserted_by, updated_by, run_key, record_version)
                VALUES ('wire', X'6869', ?, ?, ?, 'test', 'test', ?, 1)
                """, SqlTime.ts(now), SqlTime.ts(now), SqlTime.ts(now), runKey);
        box.jdbc.update("""
                INSERT INTO dim_outlet (domain, name, bias) VALUES ('example.com', 'Example', 'CENTER')
                """);
        box.jdbc.update("""
                INSERT INTO dim_story (title, summary, origin, created_at, created_date_key)
                VALUES ('Harbor vote', 'A briefing', 'MANUAL', ?, 20240601)
                """, SqlTime.ts(now));
        long storyKey = box.jdbc.queryForObject(
                "SELECT story_key FROM dim_story WHERE title = 'Harbor vote'", Long.class);
        long outletKey = box.jdbc.queryForObject(
                "SELECT outlet_key FROM dim_outlet WHERE domain = 'example.com'", Long.class);
        box.jdbc.update("""
                INSERT INTO fact_article (url, title, fetch_status, domain, story_key, outlet_key)
                VALUES ('https://example.com/city-council', 'Harbor vote', 'OK', 'example.com', ?, ?)
                """, storyKey, outletKey);
        box.jdbc.update("""
                INSERT INTO lean.sample (
                    sample_code, domain, publisher_code, window_start, window_end,
                    headline_count, distinct_date_count, eligible, gate_reason,
                    selection_assessed, already_in_seed_catalog,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES ('sample-1', 'example.com', 'example', DATE '2024-06-01', DATE '2024-06-02',
                    1, 1, FALSE, 'empty', FALSE, FALSE, ?, ?, 'test', 'test', 1)
                """, SqlTime.ts(now), SqlTime.ts(now));
        long sampleKey = box.jdbc.queryForObject(
                "SELECT sample_key FROM lean.sample WHERE sample_code = 'sample-1'", Long.class);
        box.jdbc.update("""
                INSERT INTO lean.sample_article (
                    sample_key, article_key, headline,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, 'Council adopts the budget', ?, ?, 'test', 'test', 1)
                """, sampleKey, articleKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO lean.review (
                    sample_key, reviewer_id, label, support_article_keys,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'r1', 'CENTER', '1', ?, ?, 'test', 'test', 1)
                """, sampleKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO lean.adjudication (
                    sample_key, label,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'CENTER', ?, ?, 'test', 'test', 1)
                """, sampleKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO lean.proposal (
                    sample_key, model_version, proposed_bias, side, abstain, confidence,
                    evidence, already_in_seed_catalog, not_a_measurement, status,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, 'v1', NULL, NULL, TRUE, 0,
                    '{}', FALSE, TRUE, 'ABSTAINED', ?, ?, 'test', 'test', 1)
                """, sampleKey, SqlTime.ts(now), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO cluster.fact_feature (
                    article_key, embedder_version, headline, normalized_headline, content_hash, embedding,
                    action_lemma, object_tokens, content_tokens, publisher_code, published_at)
                VALUES (?, 'hashing-v1', 'Council adopts the budget', 'council adopts the budget',
                    'abc', '0', 'pass', 'budget', 'council budget', 'example', ?)
                """, articleKey, SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO cluster.dim_event (
                    story_key, core_article_key, core_headline, confirmed_tokens, member_version,
                    approved_content_hash, confidence, published_at, opened_at)
                VALUES (?, ?, 'Council adopts the budget', '', 1, 'abc', 1, ?, ?)
                """, storyKey, articleKey, SqlTime.ts(now), SqlTime.ts(now));
        long eventKey = box.jdbc.queryForObject("SELECT event_key FROM cluster.dim_event", Long.class);
        box.jdbc.update(
                "INSERT INTO cluster.fact_posting (event_key, token, kind) VALUES (?, 'budget', 'object')",
                eventKey);
        box.jdbc.update("""
                INSERT INTO cluster.fact_membership (
                    article_key, event_key, state, object_score, cosine, entity_score, time_score,
                    lemma_score, place_score, actor)
                VALUES (?, ?, 'APPROVED', 1, 1, 1, 1, 1, 1, 'test')
                """, articleKey, eventKey);
        box.jdbc.update("""
                INSERT INTO cluster.fact_briefing (
                    event_key, member_version, overview, cited_article_keys, approved_content_hash, written_at)
                VALUES (?, 1, 'A briefing', ?, 'abc', ?)
                """, eventKey, Long.toString(articleKey), SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO cluster.fact_audit (action, event_key, article_key, actor, occurred_at)
                VALUES ('CREATE', ?, ?, 'test', ?)
                """, eventKey, articleKey, SqlTime.ts(now));
        box.jdbc.update("""
                INSERT INTO cluster.fact_run (
                    articles_seen, cache_hits, candidates_scored, assigned, created, reviewed, elapsed_ms, started_at)
                VALUES (1, 0, 0, 0, 1, 0, 1, ?)
                """, SqlTime.ts(now));
    }

    private int count(String table) {
        Integer count = box.jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private String text(String sql) {
        return box.jdbc.queryForObject(sql, (rs, row) -> rs.getString(1));
    }

    private Long longOrNull(String sql) {
        return box.jdbc.queryForObject(sql, (rs, row) -> {
            long value = rs.getLong(1);
            return rs.wasNull() ? null : value;
        });
    }

    private static String line(String output, String key) {
        String prefix = key + "=";
        for (String row : output.split("\n")) {
            if (row.startsWith(prefix)) {
                return row.substring(prefix.length());
            }
        }
        throw new AssertionError("missing " + key + " in\n" + output);
    }

    private static Set<Path> sqlFiles(Path root) {
        try (var stream = Files.walk(root)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".sql"))
                    .collect(Collectors.toCollection(TreeSet::new));
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private static Set<String> backupNames() throws IOException {
        if (!Files.isDirectory(OPERATOR_BACKUPS)) {
            return Set.of();
        }
        try (var stream = Files.list(OPERATOR_BACKUPS)) {
            return stream.map(path -> path.getFileName().toString())
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }
}
