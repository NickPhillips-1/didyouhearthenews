package com.newsrater.lean;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LeanProposalImportTest {

    @TempDir
    Path dir;

    @Test
    void abstainContractLeavesReutersCenterAndDoesNotInsertAnOutlet() throws Exception {
        LeanWorld world = LeanWorld.open();
        world.outlet("reuters.com", "Reuters", "CENTER");
        List<String> before = world.outlets();

        Path file = dir.resolve("proposals.jsonl");
        LeanJson.writeLines(file, List.of(
                abstain("reuters.com", "fixture-abstain", false, new BigDecimal("0.0"), true),
                abstain("unknown.example", "fixture-abstain", true, new BigDecimal("0.0"), true)));
        assertThat(world.run("import-proposals", "--file", file.toString()))
                .withFailMessage(world.lastError)
                .isZero();
        assertThat(world.run("import-proposals", "--file", file.toString()))
                .withFailMessage(world.lastError)
                .isZero();

        assertThat(world.outlets()).isEqualTo(before);
        assertThat(world.jdbc.queryForObject(
                "SELECT CAST(bias AS VARCHAR) FROM dim_outlet WHERE domain = 'reuters.com'", String.class))
                .isEqualTo("CENTER");
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM dim_outlet WHERE domain = 'unknown.example'", Integer.class)).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.proposal", Integer.class)).isEqualTo(2);
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.sample", Integer.class)).isEqualTo(2);

        Stored reuters = stored(world, "reuters.com", "fixture-abstain");
        assertThat(reuters.bias).isNull();
        assertThat(reuters.side).isNull();
        assertThat(reuters.abstain).isTrue();
        assertThat(reuters.confidence).isEqualByComparingTo("0.0");
        assertThat(reuters.notAMeasurement).isTrue();
        assertThat(reuters.status).isEqualTo("ABSTAINED");
        assertThat(reuters.seed).isTrue();
        assertThat(reuters.threshold).isEqualByComparingTo("0.55");

        Stored unknown = stored(world, "unknown.example", "fixture-abstain");
        assertThat(unknown.seed).isFalse();
        assertThat(unknown.status).isEqualTo("ABSTAINED");
        assertThat(unknown.notAMeasurement).isTrue();
        assertThat(unknown.confidence).isEqualByComparingTo("0.0");
    }

    @Test
    void supportedLabelStaysPendingAndBadContractsAreRejected() throws Exception {
        LeanWorld world = LeanWorld.open();
        Path badFlag = dir.resolve("bad-flag.jsonl");
        LeanJson.writeLines(badFlag, List.of(proposal(
                "pending.test", "v", "LEAN_LEFT", "LEFT", false, new BigDecimal("0.80"), false, evidence(
                        item(1L, "one"), item(2L, "two")))));
        ObjectNode flag = proposal(
                "pending.test", "v", "LEAN_LEFT", "LEFT", false, new BigDecimal("0.80"), false, evidence(
                        item(1L, "one"), item(2L, "two")));
        flag.put(LeanJson.NOT_A_MEASUREMENT, false);
        LeanJson.writeLines(badFlag, List.of(flag));
        assertThat(world.run("import-proposals", "--file", badFlag.toString())).isNotZero();

        Path biased = dir.resolve("biased-abstain.jsonl");
        ObjectNode biasedNode = abstain("pending.test", "v", false, new BigDecimal("0.0"), true);
        biasedNode.put(LeanJson.PROPOSED_BIAS, "LEFT");
        biasedNode.put(LeanJson.SIDE, "LEFT");
        LeanJson.writeLines(biased, List.of(biasedNode));
        assertThat(world.run("import-proposals", "--file", biased.toString())).isNotZero();

        Path nonzero = dir.resolve("nonzero.jsonl");
        LeanJson.writeLines(nonzero, List.of(
                abstain("pending.test", "v", false, new BigDecimal("0.5"), true)));
        assertThat(world.run("import-proposals", "--file", nonzero.toString())).isNotZero();

        Path untracked = dir.resolve("untracked.jsonl");
        LeanJson.writeLines(untracked, List.of(proposal(
                "pending.test", "v", "UNTRACKED", "CENTER", false, new BigDecimal("0.80"), true, evidence(
                        item(1L, "one"), item(2L, "two")))));
        assertThat(world.run("import-proposals", "--file", untracked.toString())).isNotZero();

        Path wrongSide = dir.resolve("wrong-side.jsonl");
        LeanJson.writeLines(wrongSide, List.of(proposal(
                "pending.test", "v", "LEAN_LEFT", "LEAN_LEFT", false, new BigDecimal("0.80"), true, evidence(
                        item(1L, "one"), item(2L, "two")))));
        assertThat(world.run("import-proposals", "--file", wrongSide.toString())).isNotZero();
        assertThat(world.lastError).contains("side does not match");

        Path unknownField = dir.resolve("unknown-field.jsonl");
        ObjectNode extra = proposal(
                "pending.test", "v", "LEAN_LEFT", "LEFT", false, new BigDecimal("0.80"), true, evidence(
                        item(1L, "one"), item(2L, "two")));
        extra.put("score", 1);
        LeanJson.writeLines(unknownField, List.of(extra));
        assertThat(world.run("import-proposals", "--file", unknownField.toString())).isNotZero();
        assertThat(world.lastError).contains("unknown field");

        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.proposal", Integer.class)).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM dim_outlet", Integer.class)).isZero();

        Path good = dir.resolve("good.jsonl");
        LeanJson.writeLines(good, List.of(proposal(
                "pending.test", "v1", "LEAN_LEFT", "LEFT", false, new BigDecimal("0.80"), true, evidence(
                        item(1L, "one"), item(2L, "two")))));
        assertThat(world.run("import-proposals", "--file", good.toString()))
                .withFailMessage(world.lastError)
                .isZero();
        Stored stored = stored(world, "pending.test", "v1");
        assertThat(stored.bias).isEqualTo("LEAN_LEFT");
        assertThat(stored.side).isEqualTo("LEFT");
        assertThat(stored.abstain).isFalse();
        assertThat(stored.status).isEqualTo("PENDING");
        assertThat(stored.notAMeasurement).isTrue();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM dim_outlet", Integer.class)).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.proposal", Integer.class)).isEqualTo(1);
    }

    @Test
    void verifyProposalChecksTheSnapshotAndDoesNotWriteDimOutlet() throws Exception {
        LeanWorld world = LeanWorld.open();
        world.domain("verify", "verify.test");
        world.outlet("verify.test", "Verify Gazette", "LEAN_RIGHT");
        String[] headlines = {
                "Harbor vote opens",
                "Harbor vote stalls",
                "Budget line",
                "School board",
                "Harbor vote closes",
                "Transit grant",
                "Park plan",
                "Library hours"
        };
        for (int i = 0; i < headlines.length; i++) {
            world.article("verify", "verify.test", i + 1L, headlines[i],
                    i < 4 ? "2026-11-09" : "2026-11-10", "verify-rss");
        }
        assertThat(world.run("export", "--from", "2026-11-09", "--to", "2026-11-29",
                "--out", dir.resolve("samples.jsonl").toString(),
                "--blind", dir.resolve("blind.jsonl").toString()))
                .withFailMessage(world.lastError)
                .isZero();

        Path file = dir.resolve("verify-proposals.jsonl");
        LeanJson.writeLines(file, List.of(
                proposal("verify.test", "v-one", "CENTER", "CENTER", false, new BigDecimal("0.70"), false,
                        evidence(item(1L, headlines[0]))),
                proposal("verify.test", "v-dates", "CENTER", "CENTER", false, new BigDecimal("0.70"), false,
                        evidence(item(1L, headlines[0]), item(2L, headlines[1]))),
                proposal("verify.test", "v-mismatch", "CENTER", "CENTER", false, new BigDecimal("0.70"), false,
                        evidence(item(1L, "not the snapshot"), item(5L, headlines[4]))),
                proposal("verify.test", "v-blank", "CENTER", "CENTER", false, new BigDecimal("0.70"), false,
                        evidence(item(1L, headlines[0]), item(5L, headlines[4]))),
                proposal("verify.test", "v-ok", "CENTER", "CENTER", false, new BigDecimal("0.70"), false,
                        evidence(item(1L, headlines[0]), item(5L, headlines[4])))));
        assertThat(world.run("import-proposals", "--file", file.toString()))
                .withFailMessage(world.lastError)
                .isZero();
        List<String> outlets = world.outlets();

        assertThat(verify(world, "v-one", "harbor", 2L)).isNotZero();
        assertThat(world.lastError).contains("two evidence");
        assertThat(stored(world, "verify.test", "v-one").status).isEqualTo("PENDING");

        assertThat(verify(world, "v-dates", "harbor", 2L)).isNotZero();
        assertThat(world.lastError).contains("published date");
        assertThat(stored(world, "verify.test", "v-dates").status).isEqualTo("PENDING");

        assertThat(verify(world, "v-mismatch", "harbor", 2L)).isNotZero();
        assertThat(world.lastError).contains("does not match");
        assertThat(stored(world, "verify.test", "v-mismatch").status).isEqualTo("PENDING");

        assertThat(verify(world, "v-blank", "   ", 2L)).isNotZero();
        assertThat(stored(world, "verify.test", "v-blank").status).isEqualTo("PENDING");

        assertThat(verify(world, "v-ok", "harbor", 2L)).withFailMessage(world.lastError).isZero();
        assertThat(stored(world, "verify.test", "v-ok").status).isEqualTo("APPROVED");
        assertThat(stored(world, "verify.test", "v-ok").bias).isEqualTo("CENTER");
        assertThat(world.outlets()).isEqualTo(outlets);
        assertThat(world.jdbc.queryForObject(
                "SELECT CAST(bias AS VARCHAR) FROM dim_outlet WHERE domain = 'verify.test'", String.class))
                .isEqualTo("LEAN_RIGHT");

        Path retry = dir.resolve("retry.jsonl");
        LeanJson.writeLines(retry, List.of(proposal(
                "verify.test", "v-ok", "LEFT", "LEFT", false, new BigDecimal("0.90"), false,
                evidence(item(1L, headlines[0]), item(5L, headlines[4])))));
        assertThat(world.run("import-proposals", "--file", retry.toString())).isZero();
        Stored approved = stored(world, "verify.test", "v-ok");
        assertThat(approved.status).isEqualTo("APPROVED");
        assertThat(approved.bias).isEqualTo("CENTER");
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM lean.proposal WHERE model_version = 'v-ok'", Integer.class)).isEqualTo(1);
        assertThat(world.outlets()).isEqualTo(outlets);
        assertThat(world.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ingest.fact_ingestion_run", Integer.class)).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM fact_article", Integer.class)).isZero();
    }

    private int verify(LeanWorld world, String modelVersion, String pattern, long counterexample) {
        return world.run("verify-proposal",
                "--domain", "verify.test",
                "--from", "2026-11-09",
                "--to", "2026-11-29",
                "--model-version", modelVersion,
                "--pattern", pattern,
                "--counterexample", Long.toString(counterexample));
    }

    private static ObjectNode abstain(String domain, String modelVersion, boolean seed, BigDecimal confidence,
                                      boolean notAMeasurement) {
        ObjectNode node = base(domain, modelVersion, seed, notAMeasurement);
        node.putNull(LeanJson.PROPOSED_BIAS);
        node.putNull(LeanJson.SIDE);
        node.put(LeanJson.ABSTAIN, true);
        node.put(LeanJson.CONFIDENCE, confidence);
        node.set(LeanJson.EVIDENCE, LeanJson.array());
        return node;
    }

    private static ObjectNode proposal(String domain, String modelVersion, String bias, String side, boolean abstain,
                                       BigDecimal confidence, boolean seed, ArrayNode evidence) {
        ObjectNode node = base(domain, modelVersion, seed, true);
        node.put(LeanJson.PROPOSED_BIAS, bias);
        node.put(LeanJson.SIDE, side);
        node.put(LeanJson.ABSTAIN, abstain);
        node.put(LeanJson.CONFIDENCE, confidence);
        node.set(LeanJson.EVIDENCE, evidence);
        return node;
    }

    private static ObjectNode base(String domain, String modelVersion, boolean seed, boolean notAMeasurement) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.DOMAIN, domain);
        node.put(LeanJson.WHY, "wording");
        node.put(LeanJson.WOULD_CHANGE_MY_MIND, "a different window");
        node.put(LeanJson.ALREADY_IN_SEED_CATALOG, seed);
        node.put(LeanJson.NOT_A_MEASUREMENT, notAMeasurement);
        node.put(LeanJson.MODEL_VERSION, modelVersion);
        node.put(LeanJson.THRESHOLD, new BigDecimal("0.55"));
        node.put(LeanJson.WINDOW_START, "2026-11-09");
        node.put(LeanJson.WINDOW_END, "2026-11-29");
        return node;
    }

    private static ArrayNode evidence(ObjectNode... items) {
        ArrayNode array = LeanJson.array();
        for (ObjectNode item : items) {
            array.add(item);
        }
        return array;
    }

    private static ObjectNode item(long articleKey, String headline) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.ARTICLE_KEY, articleKey);
        node.put(LeanJson.HEADLINE, headline);
        return node;
    }

    private static Stored stored(LeanWorld world, String domain, String modelVersion) {
        return world.jdbc.queryForObject("""
                SELECT p.proposed_bias, p.side, p.abstain, p.confidence, p.not_a_measurement,
                       p.status, p.already_in_seed_catalog, p.threshold
                FROM lean.proposal p
                JOIN lean.sample s ON s.sample_key = p.sample_key
                WHERE s.domain = ? AND p.model_version = ?
                """, (rs, row) -> new Stored(
                rs.getString(1),
                rs.getString(2),
                rs.getBoolean(3),
                rs.getBigDecimal(4),
                rs.getBoolean(5),
                rs.getString(6),
                rs.getBoolean(7),
                rs.getBigDecimal(8)), domain, modelVersion);
    }

    private record Stored(
            String bias,
            String side,
            boolean abstain,
            BigDecimal confidence,
            boolean notAMeasurement,
            String status,
            boolean seed,
            BigDecimal threshold) {
    }
}
