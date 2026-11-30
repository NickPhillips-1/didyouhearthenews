package com.newsrater.lean;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.newsrater.model.Bias;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Imports proposal JSON and checks a pending row against the headline snapshot.
 * Status becomes APPROVED only in {@link #verify}. Nothing here writes {@code dim_outlet}.
 */
final class LeanProposals {

    private LeanProposals() {
    }

    static void importProposals(Connection conn, Path file) throws SQLException {
        List<JsonNode> lines = LeanJson.readLines(file);
        List<Draft> drafts = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            drafts.add(parse(lines.get(i), i + 1));
        }
        for (Draft draft : drafts) {
            long sampleKey = LeanDb.ensureSample(conn, draft.domain, draft.windowStart, draft.windowEnd);
            boolean seed = LeanDb.alreadyInSeedCatalog(conn, draft.domain);
            LeanDb.upsertProposal(conn, sampleKey, new LeanDb.ProposalRow(
                    draft.modelVersion,
                    draft.proposedBias,
                    draft.side,
                    draft.abstain,
                    draft.confidence,
                    draft.threshold,
                    draft.evidence,
                    draft.why,
                    draft.wouldChangeMyMind,
                    seed,
                    draft.status));
        }
    }

    static void verify(Connection conn, String domain, LocalDate from, LocalDate to, String modelVersion,
                       String pattern, long counterexample) throws SQLException {
        if (from.isAfter(to)) {
            throw new LeanException(1, "from is after to");
        }
        if (pattern == null || pattern.isBlank()) {
            throw new LeanException(1, "pattern is blank");
        }
        LeanDb.StoredProposal proposal = LeanDb.findProposal(conn, domain, from, to, modelVersion);
        if (proposal == null) {
            throw new LeanException(1, "no proposal for that domain, window, and model version");
        }
        if (!"PENDING".equals(proposal.status()) && !"APPROVED".equals(proposal.status())) {
            throw new LeanException(1, "proposal is not pending");
        }
        List<Evidence> evidence = readEvidence(proposal.evidence());
        if (evidence.size() < 2) {
            throw new LeanException(1, "proposal needs two evidence headlines");
        }
        Set<Long> seen = new HashSet<>();
        Set<Integer> dates = new HashSet<>();
        for (Evidence item : evidence) {
            if (!seen.add(item.articleKey)) {
                throw new LeanException(1, "evidence article keys must be distinct");
            }
            Snapshot snapshot = snapshot(conn, proposal.sampleKey(), item.articleKey);
            if (snapshot == null || snapshot.headline == null || !snapshot.headline.equals(item.headline)) {
                throw new LeanException(1, "evidence headline does not match the snapshot");
            }
            if (snapshot.publishedDateKey == null) {
                throw new LeanException(1, "evidence headline does not match the snapshot");
            }
            dates.add(snapshot.publishedDateKey);
        }
        if (dates.size() < 2) {
            throw new LeanException(1, "evidence headlines share a published date");
        }
        if (!inSnapshot(conn, proposal.sampleKey(), counterexample)) {
            throw new LeanException(1, "counterexample is not in the snapshot");
        }
        if ("APPROVED".equals(proposal.status())) {
            return;
        }
        LeanDb.approve(conn, proposal.proposalKey());
    }

    private static Draft parse(JsonNode node, int line) {
        String where = "line " + line;
        LeanJson.requireFields(node, LeanJson.PROPOSAL_FIELDS, LeanJson.PROPOSAL_REQUIRED, where);
        if (!node.get(LeanJson.NOT_A_MEASUREMENT).isBoolean() || !node.get(LeanJson.NOT_A_MEASUREMENT).booleanValue()) {
            throw new LeanException(1, where + " notAMeasurement must be true");
        }
        if (!node.get(LeanJson.ALREADY_IN_SEED_CATALOG).isBoolean()) {
            throw new LeanException(1, where + " alreadyInSeedCatalog must be a boolean");
        }
        if (!node.get(LeanJson.ABSTAIN).isBoolean()) {
            throw new LeanException(1, where + " abstain must be a boolean");
        }
        boolean abstain = node.get(LeanJson.ABSTAIN).booleanValue();
        String bias = textOrNull(node, LeanJson.PROPOSED_BIAS, where);
        String side = textOrNull(node, LeanJson.SIDE, where);
        BigDecimal confidence = number(node, LeanJson.CONFIDENCE, where);
        String status;
        if (abstain) {
            if (bias != null || side != null) {
                throw new LeanException(1, where + " abstain row has a null proposed bias and a null side");
            }
            if (confidence.compareTo(BigDecimal.ZERO) != 0) {
                throw new LeanException(1, where + " abstain confidence must be 0.0");
            }
            confidence = new BigDecimal("0.0000");
            status = "ABSTAINED";
        } else {
            if (bias == null) {
                throw new LeanException(1, where + " proposedBias is required");
            }
            String expectedSide = sideOf(bias);
            if (side == null || !side.equals(expectedSide)) {
                throw new LeanException(1, where + " side does not match proposedBias");
            }
            BigDecimal scaled = confidence.setScale(4, RoundingMode.HALF_UP);
            if (scaled.compareTo(BigDecimal.ZERO) <= 0 || scaled.compareTo(BigDecimal.ONE) > 0) {
                throw new LeanException(1, where + " confidence must be in (0, 1]");
            }
            confidence = scaled;
            side = expectedSide;
            status = "PENDING";
        }
        String domain = text(node, LeanJson.DOMAIN, where);
        String modelVersion = text(node, LeanJson.MODEL_VERSION, where);
        LocalDate windowStart = date(node, LeanJson.WINDOW_START, where);
        LocalDate windowEnd = date(node, LeanJson.WINDOW_END, where);
        if (windowStart.isAfter(windowEnd)) {
            throw new LeanException(1, where + " windowStart is after windowEnd");
        }
        List<Evidence> evidence = evidence(node.get(LeanJson.EVIDENCE), where);
        BigDecimal threshold = null;
        if (node.has(LeanJson.THRESHOLD) && !node.get(LeanJson.THRESHOLD).isNull()) {
            threshold = number(node, LeanJson.THRESHOLD, where).setScale(4, RoundingMode.HALF_UP);
        }
        return new Draft(
                domain,
                modelVersion,
                windowStart,
                windowEnd,
                bias,
                side,
                abstain,
                confidence,
                threshold,
                evidenceJson(evidence),
                textOrNull(node, LeanJson.WHY, where),
                textOrNull(node, LeanJson.WOULD_CHANGE_MY_MIND, where),
                status);
    }

    private static String sideOf(String bias) {
        Bias value;
        try {
            value = Bias.valueOf(bias);
        } catch (IllegalArgumentException e) {
            throw new LeanException(1, "proposedBias is not a catalog lean");
        }
        if (value.side() == null) {
            throw new LeanException(1, "UNTRACKED is not a proposal bias");
        }
        return value.side().name();
    }

    private static List<Evidence> evidence(JsonNode node, String where) {
        if (node == null || !node.isArray()) {
            throw new LeanException(1, where + " evidence must be an array");
        }
        List<Evidence> items = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int index = 0;
        for (JsonNode item : node) {
            index++;
            if (!item.isObject()) {
                throw new LeanException(1, where + " evidence item " + index + " must be an object");
            }
            LeanJson.requireFields(item, LeanJson.EVIDENCE_FIELDS, LeanJson.EVIDENCE_FIELDS,
                    where + " evidence item " + index);
            JsonNode key = item.get(LeanJson.ARTICLE_KEY);
            if (!key.isIntegralNumber()) {
                throw new LeanException(1, where + " evidence articleKey must be an integer");
            }
            long articleKey = key.longValue();
            if (!seen.add(articleKey)) {
                throw new LeanException(1, where + " repeats an evidence articleKey");
            }
            if (!item.get(LeanJson.HEADLINE).isTextual()) {
                throw new LeanException(1, where + " evidence headline must be text");
            }
            items.add(new Evidence(articleKey, item.get(LeanJson.HEADLINE).asText()));
        }
        return items;
    }

    private static List<Evidence> readEvidence(String json) {
        try {
            return evidence(LeanJson.JSON.readTree(json), "stored proposal");
        } catch (JsonProcessingException e) {
            throw new LeanException(1, "stored evidence is not JSON");
        }
    }

    private static String evidenceJson(List<Evidence> items) {
        ArrayNode array = LeanJson.array();
        for (Evidence item : items) {
            ObjectNode node = array.addObject();
            node.put(LeanJson.ARTICLE_KEY, item.articleKey);
            node.put(LeanJson.HEADLINE, item.headline);
        }
        try {
            return LeanJson.JSON.writeValueAsString(array);
        } catch (JsonProcessingException e) {
            throw new LeanException(1, "could not store evidence");
        }
    }

    private static Snapshot snapshot(Connection conn, long sampleKey, long articleKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT headline, published_date_key
                FROM lean.sample_article
                WHERE sample_key = ? AND article_key = ?
                """)) {
            ps.setLong(1, sampleKey);
            ps.setLong(2, articleKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                int dateKey = rs.getInt(2);
                Integer published = rs.wasNull() ? null : dateKey;
                return new Snapshot(rs.getString(1), published);
            }
        }
    }

    private static boolean inSnapshot(Connection conn, long sampleKey, long articleKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT COUNT(*) FROM lean.sample_article
                WHERE sample_key = ? AND article_key = ?
                """)) {
            ps.setLong(1, sampleKey);
            ps.setLong(2, articleKey);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) == 1;
            }
        }
    }

    private static String text(JsonNode node, String field, String where) {
        String value = textOrNull(node, field, where);
        if (value == null || value.isBlank()) {
            throw new LeanException(1, where + " " + field + " must be text");
        }
        return value;
    }

    private static String textOrNull(JsonNode node, String field, String where) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new LeanException(1, where + " " + field + " must be a string");
        }
        return value.asText();
    }

    private static BigDecimal number(JsonNode node, String field, String where) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new LeanException(1, where + " " + field + " must be a number");
        }
        return value.decimalValue();
    }

    private static LocalDate date(JsonNode node, String field, String where) {
        try {
            return LocalDate.parse(text(node, field, where));
        } catch (DateTimeParseException e) {
            throw new LeanException(1, where + " " + field + " is not a date");
        }
    }

    private record Draft(
            String domain,
            String modelVersion,
            LocalDate windowStart,
            LocalDate windowEnd,
            String proposedBias,
            String side,
            boolean abstain,
            BigDecimal confidence,
            BigDecimal threshold,
            String evidence,
            String why,
            String wouldChangeMyMind,
            String status) {
    }

    private record Evidence(long articleKey, String headline) {
    }

    private record Snapshot(String headline, Integer publishedDateKey) {
    }
}
