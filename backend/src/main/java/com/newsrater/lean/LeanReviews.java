package com.newsrater.lean;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.nio.file.Path;

/** Imports human reviews and writes an adjudication when the labels settle. */
final class LeanReviews {

    private static final Set<String> LABELS = Set.of(
            "LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT", "INCONCLUSIVE");

    private LeanReviews() {
    }

    static void importReviews(Connection conn, Path file) throws SQLException {
        List<JsonNode> lines = LeanJson.readLines(file);
        List<ReviewDraft> drafts = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            drafts.add(parse(lines.get(i), i + 1));
        }
        Set<Long> touched = new LinkedHashSet<>();
        Map<Long, Set<Long>> snapshotKeys = new HashMap<>();
        for (ReviewDraft draft : drafts) {
            long sampleKey = LeanDb.findSampleByCode(conn, draft.sampleCode);
            Set<Long> keys = snapshotKeys.get(sampleKey);
            if (keys == null) {
                keys = articleKeys(conn, sampleKey);
                snapshotKeys.put(sampleKey, keys);
            }
            for (long articleKey : draft.supportArticleKeys) {
                if (!keys.contains(articleKey)) {
                    throw new LeanException(1, "support article key is not in the sample");
                }
            }
            if (draft.counterexample != null && !keys.contains(draft.counterexample)) {
                throw new LeanException(1, "counterexample article key is not in the sample");
            }
            apply(conn, sampleKey, draft);
            touched.add(sampleKey);
        }
        for (long sampleKey : touched) {
            adjudicate(conn, sampleKey);
        }
    }

    private static ReviewDraft parse(JsonNode node, int line) {
        String where = "line " + line;
        LeanJson.requireFields(node, LeanJson.REVIEW_FIELDS, LeanJson.REVIEW_FIELDS, where);
        String sampleCode = text(node, LeanJson.SAMPLE_CODE, where);
        String reviewerId = text(node, LeanJson.REVIEWER_ID, where);
        String label = text(node, LeanJson.LABEL, where);
        if (!LABELS.contains(label)) {
            throw new LeanException(1, where + " label is not a review label");
        }
        JsonNode support = node.get(LeanJson.SUPPORT_ARTICLE_KEYS);
        if (!support.isArray()) {
            throw new LeanException(1, where + " supportArticleKeys must be an array");
        }
        List<Long> keys = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (JsonNode key : support) {
            if (!key.isIntegralNumber()) {
                throw new LeanException(1, where + " supportArticleKeys must be integers");
            }
            long articleKey = key.longValue();
            if (!seen.add(articleKey)) {
                throw new LeanException(1, where + " repeats a support article key");
            }
            keys.add(articleKey);
        }
        JsonNode counter = node.get(LeanJson.COUNTEREXAMPLE_ARTICLE_KEY);
        Long counterexample = null;
        if (!counter.isNull()) {
            if (!counter.isIntegralNumber()) {
                throw new LeanException(1, where + " counterexampleArticleKey must be an integer");
            }
            counterexample = counter.longValue();
            if (seen.contains(counterexample)) {
                throw new LeanException(1, where + " counterexample is also a support article");
            }
        }
        keys.sort(Long::compareTo);
        return new ReviewDraft(sampleCode, reviewerId, label, keys, counterexample, canonical(keys));
    }

    private static void apply(Connection conn, long sampleKey, ReviewDraft draft) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT label, support_article_keys, counterexample_article_key
                FROM lean.review
                WHERE sample_key = ? AND reviewer_id = ?
                """)) {
            ps.setLong(1, sampleKey);
            ps.setString(2, draft.reviewerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Long storedCounter = rs.getLong(3);
                    if (rs.wasNull()) {
                        storedCounter = null;
                    }
                    boolean same = draft.label.equals(rs.getString(1))
                            && draft.supportJson.equals(rs.getString(2))
                            && Objects.equals(draft.counterexample, storedCounter);
                    if (same) {
                        return;
                    }
                    throw new LeanException(1, "reviewer already recorded a different label for this sample");
                }
            }
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lean.review (
                    sample_key, reviewer_id, label, support_article_keys, counterexample_article_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
                """)) {
            ps.setLong(1, sampleKey);
            ps.setString(2, draft.reviewerId);
            ps.setString(3, draft.label);
            ps.setString(4, draft.supportJson);
            if (draft.counterexample == null) {
                ps.setNull(5, Types.BIGINT);
            } else {
                ps.setLong(5, draft.counterexample);
            }
            ps.setObject(6, now);
            ps.setObject(7, now);
            ps.setString(8, LeanDb.ACTOR);
            ps.setString(9, LeanDb.ACTOR);
            ps.executeUpdate();
        }
    }

    private static void adjudicate(Connection conn, long sampleKey) throws SQLException {
        List<String> labels = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT label FROM lean.review WHERE sample_key = ? ORDER BY review_key")) {
            ps.setLong(1, sampleKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    labels.add(rs.getString(1));
                }
            }
        }
        String decided = decidedLabel(labels);
        if (decided == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lean.adjudication (
                    sample_key, label, inserted_at, updated_at, inserted_by, updated_by, record_version)
                SELECT ?, ?, ?, ?, ?, ?, 1
                WHERE NOT EXISTS (SELECT 1 FROM lean.adjudication WHERE sample_key = ?)
                """)) {
            ps.setLong(1, sampleKey);
            ps.setString(2, decided);
            ps.setObject(3, now);
            ps.setObject(4, now);
            ps.setString(5, LeanDb.ACTOR);
            ps.setString(6, LeanDb.ACTOR);
            ps.setLong(7, sampleKey);
            ps.executeUpdate();
        }
    }

    /** Two agreeing labels settle. A disagreement waits for a third review. A split of three or more is INCONCLUSIVE. */
    static String decidedLabel(List<String> labels) {
        if (labels.size() < 2) {
            return null;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (String label : labels) {
            counts.merge(label, 1, Integer::sum);
        }
        if (counts.size() == 1) {
            return labels.get(0);
        }
        if (labels.size() == 2) {
            return null;
        }
        int max = 0;
        String leader = null;
        boolean tie = false;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > max) {
                max = entry.getValue();
                leader = entry.getKey();
                tie = false;
            } else if (entry.getValue() == max) {
                tie = true;
            }
        }
        return tie ? "INCONCLUSIVE" : leader;
    }

    private static Set<Long> articleKeys(Connection conn, long sampleKey) throws SQLException {
        Set<Long> keys = new HashSet<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT article_key FROM lean.sample_article WHERE sample_key = ?")) {
            ps.setLong(1, sampleKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    keys.add(rs.getLong(1));
                }
            }
        }
        return keys;
    }

    private static String text(JsonNode node, String field, String where) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new LeanException(1, where + " " + field + " must be text");
        }
        return value.asText();
    }

    private static String canonical(List<Long> keys) {
        try {
            return LeanJson.JSON.writeValueAsString(keys);
        } catch (JsonProcessingException e) {
            throw new LeanException(1, "could not store support article keys");
        }
    }

    private record ReviewDraft(
            String sampleCode,
            String reviewerId,
            String label,
            List<Long> supportArticleKeys,
            Long counterexample,
            String supportJson) {
    }
}
