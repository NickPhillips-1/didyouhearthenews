package com.newsrater.lean;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LeanReviewImportTest {

    @TempDir
    Path dir;

    @Test
    void agreementWritesAnAdjudicationAndASplitWaitsForAThirdReview() throws Exception {
        assertThat(LeanReviews.decidedLabel(List.of("CENTER", "CENTER"))).isEqualTo("CENTER");
        assertThat(LeanReviews.decidedLabel(List.of("LEFT", "RIGHT"))).isNull();
        assertThat(LeanReviews.decidedLabel(List.of("LEFT", "RIGHT", "CENTER"))).isEqualTo("INCONCLUSIVE");
        assertThat(LeanReviews.decidedLabel(List.of("LEFT", "LEFT", "RIGHT"))).isEqualTo("LEFT");
        assertThat(LeanReviews.decidedLabel(List.of("INCONCLUSIVE", "INCONCLUSIVE"))).isEqualTo("INCONCLUSIVE");

        LeanWorld world = LeanWorld.open();
        world.domain("agree", "agree.test");
        world.domain("split", "split.test");
        world.domain("inc", "inc.test");
        world.article("agree", "agree.test", 1L, "Harbor vote opens", "2026-11-09", "agree-rss");
        world.article("agree", "agree.test", 2L, "Harbor vote closes", "2026-11-10", "agree-rss");
        Path audit = dir.resolve("samples.jsonl");
        Path blind = dir.resolve("blind.jsonl");
        assertThat(world.run("export", "--from", "2026-11-09", "--to", "2026-11-29",
                "--out", audit.toString(), "--blind", blind.toString()))
                .withFailMessage(world.lastError)
                .isZero();

        String agree = sampleCode(world, "agree.test");
        String split = sampleCode(world, "split.test");
        String inc = sampleCode(world, "inc.test");
        Path reviews = dir.resolve("reviews.jsonl");
        LeanJson.writeLines(reviews, List.of(
                review(agree, "ada", "CENTER", new long[] {1L}, 2L),
                review(agree, "bea", "CENTER", new long[] {2L}, 1L),
                review(split, "ada", "LEFT", new long[0], null),
                review(split, "bea", "RIGHT", new long[0], null),
                review(inc, "ada", "INCONCLUSIVE", new long[0], null),
                review(inc, "bea", "INCONCLUSIVE", new long[0], null)));
        assertThat(world.run("import-reviews", "--file", reviews.toString()))
                .withFailMessage(world.lastError)
                .isZero();

        assertThat(adjudication(world, "agree.test")).containsExactly("CENTER");
        assertThat(adjudication(world, "split.test")).isEmpty();
        assertThat(adjudication(world, "inc.test")).containsExactly("INCONCLUSIVE");
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.review", Integer.class)).isEqualTo(6);

        Path third = dir.resolve("third.jsonl");
        LeanJson.writeLines(third, List.of(review(split, "cy", "LEFT", new long[0], null)));
        assertThat(world.run("import-reviews", "--file", third.toString())).isZero();
        assertThat(adjudication(world, "split.test")).containsExactly("LEFT");

        assertThat(world.run("import-reviews", "--file", reviews.toString())).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.review", Integer.class)).isEqualTo(7);

        Path changed = dir.resolve("changed.jsonl");
        LeanJson.writeLines(changed, List.of(review(agree, "ada", "RIGHT", new long[] {1L}, 2L)));
        assertThat(world.run("import-reviews", "--file", changed.toString())).isNotZero();
        assertThat(world.jdbc.queryForObject("""
                SELECT label FROM lean.review r
                JOIN lean.sample s ON s.sample_key = r.sample_key
                WHERE s.domain = 'agree.test' AND r.reviewer_id = 'ada'
                """, String.class)).isEqualTo("CENTER");
        assertThat(adjudication(world, "agree.test")).containsExactly("CENTER");
    }

    @Test
    void aForeignArticleKeyRollsTheFileBack() throws Exception {
        LeanWorld world = LeanWorld.open();
        world.domain("agree", "agree.test");
        world.article("agree", "agree.test", 1L, "Harbor vote opens", "2026-11-09", "agree-rss");
        assertThat(world.run("export", "--from", "2026-11-09", "--to", "2026-11-29",
                "--out", dir.resolve("samples.jsonl").toString(),
                "--blind", dir.resolve("blind.jsonl").toString())).isZero();
        String code = sampleCode(world, "agree.test");
        Path reviews = dir.resolve("bad-reviews.jsonl");
        LeanJson.writeLines(reviews, List.of(
                review(code, "ada", "CENTER", new long[] {1L}, null),
                review(code, "bea", "CENTER", new long[] {9L}, null)));
        assertThat(world.run("import-reviews", "--file", reviews.toString())).isNotZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.review", Integer.class)).isZero();
        assertThat(world.jdbc.queryForObject("SELECT COUNT(*) FROM lean.adjudication", Integer.class)).isZero();
    }

    private static ObjectNode review(String sampleCode, String reviewerId, String label, long[] support,
                                     Long counterexample) {
        ObjectNode node = LeanJson.object();
        node.put(LeanJson.SAMPLE_CODE, sampleCode);
        node.put(LeanJson.REVIEWER_ID, reviewerId);
        node.put(LeanJson.LABEL, label);
        var keys = node.putArray(LeanJson.SUPPORT_ARTICLE_KEYS);
        for (long key : support) {
            keys.add(key);
        }
        if (counterexample == null) {
            node.putNull(LeanJson.COUNTEREXAMPLE_ARTICLE_KEY);
        } else {
            node.put(LeanJson.COUNTEREXAMPLE_ARTICLE_KEY, counterexample);
        }
        return node;
    }

    private static String sampleCode(LeanWorld world, String domain) {
        return world.jdbc.queryForObject(
                "SELECT sample_code FROM lean.sample WHERE domain = ?", String.class, domain);
    }

    private static List<String> adjudication(LeanWorld world, String domain) {
        return world.jdbc.query("""
                SELECT a.label FROM lean.adjudication a
                JOIN lean.sample s ON s.sample_key = a.sample_key
                WHERE s.domain = ?
                """, (rs, row) -> rs.getString(1), domain);
    }
}
