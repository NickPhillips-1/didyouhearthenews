package com.newsrater.cluster;

import com.newsrater.ingest.ContentHash;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The grouping algorithm this process runs: rule version, embedder version, thresholds, and a hash
 * over those thresholds and the checked-in lexicon files. Computed once at startup and stamped on
 * every decision, trace, and pass, so history can be split by version without a query.
 */
@Component
public class AlgorithmVersion {

    static final List<String> LEXICON_FILES = List.of(
            "cluster/people.txt", "cluster/places.txt", "cluster/institutions.txt", "cluster/verbs.txt");

    private final String id;
    private final String configHash;
    private final String lexiconHash;
    private final Map<String, String> thresholds;

    public AlgorithmVersion() {
        this.thresholds = thresholds();
        this.lexiconHash = ContentHash.sha256(lexicon());
        StringBuilder config = new StringBuilder();
        config.append(ClusterEngine.VERSION).append('\n').append(Embedder.VERSION).append('\n');
        thresholds.forEach((name, value) -> config.append(name).append('=').append(value).append('\n'));
        config.append(lexiconHash);
        this.configHash = ContentHash.sha256(config.toString());
        this.id = ClusterEngine.VERSION + "+" + Embedder.VERSION + "+" + configHash.substring(0, 10);
    }

    public String id() {
        return id;
    }

    public String engineVersion() {
        return ClusterEngine.VERSION;
    }

    public String embedderVersion() {
        return Embedder.VERSION;
    }

    public String configHash() {
        return configHash;
    }

    public String lexiconHash() {
        return lexiconHash;
    }

    /** Constant name to value, in a fixed order. */
    public Map<String, String> thresholdValues() {
        return thresholds;
    }

    /** {@code name=value} lines joined with {@code ;}, the stored form. */
    public String encodedThresholds() {
        return encode(thresholds);
    }

    public static String encode(Map<String, String> values) {
        List<String> parts = new ArrayList<>();
        values.forEach((name, value) -> parts.add(name + "=" + value));
        return String.join(";", parts);
    }

    public static Map<String, String> decode(String encoded) {
        Map<String, String> values = new LinkedHashMap<>();
        if (encoded == null || encoded.isBlank()) {
            return values;
        }
        for (String part : encoded.split(";")) {
            int equals = part.indexOf('=');
            if (equals > 0) {
                values.put(part.substring(0, equals), part.substring(equals + 1));
            }
        }
        return values;
    }

    private static Map<String, String> thresholds() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("ClusterEngine.OBJECT_AGREE", Double.toString(ClusterEngine.OBJECT_AGREE));
        values.put("ClusterEngine.HOLD_OBJECT", Double.toString(ClusterEngine.HOLD_OBJECT));
        values.put("ClusterEngine.HOLD_OBJECTS", Integer.toString(ClusterEngine.HOLD_OBJECTS));
        values.put("ClusterEngine.CONTENT_FLOOR", Integer.toString(ClusterEngine.CONTENT_FLOOR));
        values.put("ClusterEngine.MIN_TIME", Double.toString(ClusterEngine.MIN_TIME));
        values.put("ClusterEngine.NEAR", ClusterEngine.NEAR.toString());
        values.put("ClusterEngine.FAR", ClusterEngine.FAR.toString());
        values.put("ClusterEngine.MAX_CANDIDATES", Integer.toString(ClusterEngine.MAX_CANDIDATES));
        values.put("ClusterStore.MAX_RETRIEVAL_TOKENS", Integer.toString(ClusterStore.MAX_RETRIEVAL_TOKENS));
        values.put("Embedder.DIMENSIONS", Integer.toString(Embedder.DIMENSIONS));
        return values;
    }

    private static String lexicon() {
        StringBuilder all = new StringBuilder();
        for (String resource : LEXICON_FILES) {
            all.append(resource).append('\n');
            try (InputStream stream = AlgorithmVersion.class.getClassLoader().getResourceAsStream(resource)) {
                if (stream != null) {
                    all.append(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                }
            } catch (IOException ex) {
                all.append("unreadable");
            }
            all.append('\n');
        }
        return all.toString();
    }
}
