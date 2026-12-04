package com.newsrater.cluster;

import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.stereotype.Component;

/**
 * {@code hashing-v1}: 256-d hashed unigrams and bigrams of the case-folded
 * headline, L2-normalized. A later model is a new version, not a migration.
 * Cosine is one feature. It is not the assign cutoff.
 */
@Component
public class Embedder {

    public static final String VERSION = "hashing-v1";
    public static final int DIMENSIONS = 256;

    private final HashFunction murmur = Hashing.murmur3_32_fixed();

    public float[] embed(String normalized) {
        float[] vector = new float[DIMENSIONS];
        if (normalized == null || normalized.isBlank()) {
            return vector;
        }
        String[] tokens = normalized.split(" ");
        for (String token : tokens) {
            if (!token.isEmpty()) {
                add(vector, token);
            }
        }
        for (int i = 0; i < tokens.length - 1; i++) {
            if (!tokens[i].isEmpty() && !tokens[i + 1].isEmpty()) {
                add(vector, tokens[i] + " " + tokens[i + 1]);
            }
        }
        return normalize(vector);
    }

    public static String encode(float[] vector) {
        StringBuilder encoded = new StringBuilder(vector.length * 8);
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                encoded.append(' ');
            }
            encoded.append(vector[i]);
        }
        return encoded.toString();
    }

    public static float[] decode(String encoded) {
        float[] vector = new float[DIMENSIONS];
        if (encoded == null || encoded.isBlank()) {
            return vector;
        }
        String[] parts = encoded.trim().split(" ");
        for (int i = 0; i < parts.length && i < DIMENSIONS; i++) {
            vector[i] = Float.parseFloat(parts[i]);
        }
        return vector;
    }

    public static double cosine(float[] left, float[] right) {
        if (left == null || right == null) {
            return 0;
        }
        int length = Math.min(left.length, right.length);
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < length; i++) {
            dot += left[i] * (double) right[i];
            leftNorm += left[i] * (double) left[i];
            rightNorm += right[i] * (double) right[i];
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private void add(float[] vector, String feature) {
        int hash = murmur.hashString(feature, StandardCharsets.UTF_8).asInt();
        int index = Math.floorMod(hash, DIMENSIONS);
        float sign = ((hash >>> 16) & 1) == 0 ? 1f : -1f;
        vector[index] += sign;
    }

    private static float[] normalize(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += value * (double) value;
        }
        if (sum == 0) {
            return vector;
        }
        float norm = (float) Math.sqrt(sum);
        float[] scaled = Arrays.copyOf(vector, vector.length);
        for (int i = 0; i < scaled.length; i++) {
            scaled[i] /= norm;
        }
        return scaled;
    }
}
