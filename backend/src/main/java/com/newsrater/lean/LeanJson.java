package com.newsrater.lean;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** JSONL field names shared by the audit file, the blind packet, reviews, and proposals. */
public final class LeanJson {

    public static final String SAMPLE_CODE = "sampleCode";
    public static final String ARTICLE_KEY = "articleKey";
    public static final String HEADLINE = "headline";
    public static final String PUBLISHED_AT = "publishedAt";

    public static final String DOMAIN = "domain";
    public static final String PUBLISHER_CODE = "publisherCode";
    public static final String SOURCE_CODES = "sourceCodes";
    public static final String ARTICLE_KEYS = "articleKeys";
    public static final String TIMESTAMPS = "timestamps";
    public static final String ARTICLES = "articles";
    public static final String PUBLISHED_DATE_KEY = "publishedDateKey";
    public static final String HEADLINE_HASH = "headlineHash";
    public static final String ALREADY_IN_SEED_CATALOG = "alreadyInSeedCatalog";
    public static final String ELIGIBLE = "eligible";
    public static final String WINDOW_START = "windowStart";
    public static final String WINDOW_END = "windowEnd";
    public static final String SELECTION_ASSESSED = "selectionAssessed";
    public static final String LARGEST_EVENT_SHARE = "largestEventShare";

    public static final String REVIEWER_ID = "reviewerId";
    public static final String LABEL = "label";
    public static final String SUPPORT_ARTICLE_KEYS = "supportArticleKeys";
    public static final String COUNTEREXAMPLE_ARTICLE_KEY = "counterexampleArticleKey";

    public static final String PROPOSED_BIAS = "proposedBias";
    public static final String SIDE = "side";
    public static final String ABSTAIN = "abstain";
    public static final String CONFIDENCE = "confidence";
    public static final String EVIDENCE = "evidence";
    public static final String WHY = "why";
    public static final String WOULD_CHANGE_MY_MIND = "wouldChangeMyMind";
    public static final String NOT_A_MEASUREMENT = "notAMeasurement";
    public static final String MODEL_VERSION = "modelVersion";
    public static final String THRESHOLD = "threshold";

    static final Set<String> REVIEW_FIELDS = Set.of(
            SAMPLE_CODE, REVIEWER_ID, LABEL, SUPPORT_ARTICLE_KEYS, COUNTEREXAMPLE_ARTICLE_KEY);

    static final Set<String> PROPOSAL_FIELDS = Set.of(
            DOMAIN, PROPOSED_BIAS, SIDE, ABSTAIN, CONFIDENCE, EVIDENCE, WHY, WOULD_CHANGE_MY_MIND,
            ALREADY_IN_SEED_CATALOG, NOT_A_MEASUREMENT, MODEL_VERSION, THRESHOLD, WINDOW_START, WINDOW_END);

    static final Set<String> PROPOSAL_REQUIRED = Set.of(
            DOMAIN, PROPOSED_BIAS, SIDE, ABSTAIN, CONFIDENCE, EVIDENCE, WHY, WOULD_CHANGE_MY_MIND,
            ALREADY_IN_SEED_CATALOG, NOT_A_MEASUREMENT, MODEL_VERSION, WINDOW_START, WINDOW_END);

    static final Set<String> EVIDENCE_FIELDS = Set.of(ARTICLE_KEY, HEADLINE);

    static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private LeanJson() {
    }

    static List<JsonNode> readLines(Path path) {
        if (!Files.isRegularFile(path)) {
            throw new LeanException(1, "file not found: " + path);
        }
        String text;
        try {
            text = Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new LeanException(1, "could not read " + path);
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.isEmpty()) {
            return List.of();
        }
        String[] lines = text.split("\n", -1);
        List<JsonNode> nodes = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            if (line.isBlank()) {
                if (i == lines.length - 1) {
                    continue;
                }
                throw new LeanException(1, "blank line " + (i + 1));
            }
            try {
                JsonNode node = JSON.readTree(line);
                if (!node.isObject()) {
                    throw new LeanException(1, "line " + (i + 1) + " is not an object");
                }
                nodes.add(node);
            } catch (JsonProcessingException e) {
                throw new LeanException(1, "line " + (i + 1) + " is not JSON");
            }
        }
        return nodes;
    }

    static void writeLines(Path path, List<ObjectNode> lines) {
        StringBuilder body = new StringBuilder();
        for (ObjectNode line : lines) {
            try {
                body.append(JSON.writeValueAsString(line)).append('\n');
            } catch (JsonProcessingException e) {
                throw new LeanException(1, "could not write " + path);
            }
        }
        writeAtomic(path, body.toString());
    }

    static void requireFields(JsonNode node, Set<String> allowed, Set<String> required, String where) {
        Set<String> present = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                throw new LeanException(1, where + " has unknown field " + name);
            }
            present.add(name);
        }
        for (String name : required) {
            if (!present.contains(name)) {
                throw new LeanException(1, where + " is missing " + name);
            }
        }
    }

    static ObjectNode object() {
        return JSON.createObjectNode();
    }

    static ArrayNode array() {
        return JSON.createArrayNode();
    }

    private static void writeAtomic(Path path, String body) {
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
            Files.writeString(tmp, body, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new LeanException(1, "could not write " + path);
        }
    }
}
