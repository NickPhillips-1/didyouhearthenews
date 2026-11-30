package com.newsrater.lean;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.newsrater.ingest.ContentHash;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LeanExportTest {

    @TempDir
    Path dir;

    @Test
    void eligibilityAndBlindPacketOmitDomainAndPublisherName() throws Exception {
        assertThat(LeanCli.class.getAnnotations()).isEmpty();
        assertThat(LeanCli.DEFAULT_JDBC_URL)
                .isEqualTo("jdbc:h2:file:./data/newsrater;AUTO_SERVER=TRUE;IFEXISTS=TRUE");

        LeanWorld world = LeanWorld.open();
        world.domain("pass", "pass.test");
        world.domain("onedate", "onedate.test");
        world.domain("empty", "empty.test");
        world.outlet("pass.test", "Pass Gazette", "CENTER");
        String[] headlines = {
                "Council delays the harbor vote",
                "Mayor's \"no\" on the levy",
                "Bridge inspection starts",
                "School board picks a site",
                "Harbor vote returns Tuesday",
                "Transit grant is awarded",
                "Park plan draws a crowd",
                "Library hours change"
        };
        for (int i = 0; i < headlines.length; i++) {
            world.article("pass", "pass.test", i + 1L, headlines[i],
                    i < 4 ? "2026-11-09" : "2026-11-10", "pass-rss");
        }
        world.bridge("pass.test", 1L, headlines[0], "pass-atom");
        for (int i = 0; i < 11; i++) {
            world.article("onedate", "onedate.test", 101L + i, "Day story " + (i + 1),
                    "2026-11-09", "onedate-rss");
        }

        Path audit = dir.resolve("samples.jsonl");
        Path blind = dir.resolve("blind.jsonl");
        assertThat(world.run("export",
                "--from", "2026-11-09",
                "--to", "2026-11-29",
                "--out", audit.toString(),
                "--blind", blind.toString()))
                .withFailMessage(world.lastError)
                .isZero();

        assertThat(eligible(world, "pass.test")).isTrue();
        assertThat(gate(world, "pass.test")).isNull();
        assertThat(eligible(world, "onedate.test")).isFalse();
        assertThat(gate(world, "onedate.test")).isEqualTo("one_date");
        assertThat(eligible(world, "empty.test")).isFalse();
        assertThat(gate(world, "empty.test")).isEqualTo("empty");
        assertThat(world.jdbc.queryForObject(
                "SELECT selection_assessed FROM lean.sample WHERE domain = 'pass.test'", Boolean.class)).isFalse();
        assertThat(world.jdbc.queryForObject(
                "SELECT largest_event_share FROM lean.sample WHERE domain = 'pass.test'", Double.class)).isNull();
        assertThat(world.jdbc.queryForObject(
                "SELECT already_in_seed_catalog FROM lean.sample WHERE domain = 'pass.test'", Boolean.class)).isTrue();
        assertThat(world.jdbc.queryForObject(
                "SELECT already_in_seed_catalog FROM lean.sample WHERE domain = 'empty.test'", Boolean.class)).isFalse();
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lean.sample_article WHERE article_key = 1", Integer.class)).isEqualTo(1);
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.sample", Integer.class)).isEqualTo(3);
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.sample_article", Integer.class)).isEqualTo(19);
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_ingestion_run", Integer.class)).isZero();

        String sampleCode = world.jdbc.queryForObject(
                "SELECT sample_code FROM lean.sample WHERE domain = 'pass.test'", String.class);
        assertThat(sampleCode).isEqualTo(LeanDb.sampleCode("pass.test",
                java.time.LocalDate.parse("2026-11-09"), java.time.LocalDate.parse("2026-11-29")));
        assertThat(sampleCode).doesNotContain("pass.test");

        String blindText = Files.readString(blind);
        assertThat(blindText).doesNotContain("pass.test")
                .doesNotContain("Pass Gazette")
                .doesNotContain("onedate.test")
                .doesNotContain("empty.test")
                .doesNotContain("CENTER");
        List<JsonNode> blindLines = lines(blind);
        assertThat(blindLines).hasSize(8);
        for (JsonNode line : blindLines) {
            assertThat(names(line)).containsExactly("sampleCode", "articleKey", "headline", "publishedAt");
            assertThat(line.get("sampleCode").asText()).isEqualTo(sampleCode);
        }
        assertThat(blindLines.get(1).get("headline").asText()).isEqualTo("Mayor's \"no\" on the levy");

        JsonNode passAudit = lines(audit).stream()
                .filter(node -> "pass.test".equals(node.get("domain").asText()))
                .findFirst()
                .orElseThrow();
        assertThat(passAudit.get("sampleCode").asText()).isEqualTo(sampleCode);
        assertThat(passAudit.get("publisherCode").asText()).isEqualTo("pass");
        assertThat(passAudit.get("eligible").asBoolean()).isTrue();
        assertThat(passAudit.get("alreadyInSeedCatalog").asBoolean()).isTrue();
        assertThat(passAudit.get("selectionAssessed").asBoolean()).isFalse();
        assertThat(passAudit.get("largestEventShare").isNull()).isTrue();
        assertThat(textValues(passAudit.get("sourceCodes"))).contains("pass-atom", "pass-rss");
        assertThat(textValues(passAudit.get("sourceCodes"))).containsExactly("pass-atom", "pass-rss");
        assertThat(passAudit.get("articleKeys")).hasSize(8);
        assertThat(passAudit.get("articles")).hasSize(8);
        List<String> exportedHeadlines = new ArrayList<>();
        passAudit.get("articles").forEach(article -> {
            assertThat(names(article)).containsExactly(
                    "articleKey", "headline", "publishedAt", "publishedDateKey", "headlineHash");
            exportedHeadlines.add(article.get("headline").asText());
        });
        assertThat(exportedHeadlines).containsExactly(headlines);
        JsonNode quoted = passAudit.get("articles").get(1);
        assertThat(quoted.get("headline").asText()).isEqualTo("Mayor's \"no\" on the levy");
        assertThat(quoted.get("publishedDateKey").asInt()).isEqualTo(20261109);
        assertThat(quoted.get("headlineHash").asText())
                .isEqualTo(ContentHash.sha256("Mayor's \"no\" on the levy"));

        JsonNode oneDateAudit = lines(audit).stream()
                .filter(node -> "onedate.test".equals(node.get("domain").asText()))
                .findFirst()
                .orElseThrow();
        assertThat(oneDateAudit.get("eligible").asBoolean()).isFalse();
        assertThat(oneDateAudit.get("articles")).hasSize(11);
        assertThat(oneDateAudit.get("articles").get(0).get("headline").asText()).isEqualTo("Day story 1");
        assertThat(blindText).doesNotContain("Day story");

        assertThat(world.run("export",
                "--from", "2026-11-09",
                "--to", "2026-11-29",
                "--out", audit.toString(),
                "--blind", blind.toString())).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.sample", Integer.class)).isEqualTo(3);
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.sample_article", Integer.class)).isEqualTo(19);
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_ingestion_run", Integer.class)).isZero();
    }

    private static boolean eligible(LeanWorld world, String domain) {
        return Boolean.TRUE.equals(world.jdbc.queryForObject(
                "SELECT eligible FROM lean.sample WHERE domain = ?", Boolean.class, domain));
    }

    private static String gate(LeanWorld world, String domain) {
        return world.jdbc.queryForObject(
                "SELECT gate_reason FROM lean.sample WHERE domain = ?",
                (rs, row) -> rs.getString(1),
                domain);
    }

    private static List<JsonNode> lines(Path path) throws Exception {
        List<JsonNode> nodes = new ArrayList<>();
        for (String line : Files.readAllLines(path)) {
            if (!line.isBlank()) {
                nodes.add(LeanJson.JSON.readTree(line));
            }
        }
        return nodes;
    }

    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> textValues(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
