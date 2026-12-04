package com.newsrater.cluster;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Neutral overview from approved headlines only. It does not invent a place, a time, or a fact. */
public final class ClusterBriefing {

    private ClusterBriefing() {
    }

    public record Line(String publisher, String url, String headline, HeadlineFeatures features) {
    }

    public record Copy(String publisher, String url) {
    }

    public static String compose(String objectText, List<Line> approved, List<Copy> copies) {
        StringBuilder text = new StringBuilder();
        if (objectText != null && !objectText.isBlank()) {
            text.append("Reports on ").append(objectText).append('.');
        } else {
            text.append("One report is in.");
        }
        if (approved != null && approved.size() > 1) {
            appendShared(text, "name", count(approved, true, false));
            appendShared(text, "place", count(approved, false, true));
            appendAlone(text, approved);
        }
        if (copies != null) {
            for (Copy copy : copies) {
                if (copy.publisher() == null || copy.url() == null) {
                    continue;
                }
                text.append(' ')
                        .append(copy.publisher())
                        .append(" carries the same report at ")
                        .append(copy.url())
                        .append('.');
            }
        }
        String overview = text.toString().trim();
        if (overview.length() > 4000) {
            return overview.substring(0, 4000);
        }
        return overview;
    }

    private static void appendShared(StringBuilder text, String kind, Map<String, Integer> counts) {
        List<String> shared = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() >= 2) {
                shared.add(entry.getKey());
            }
        }
        if (shared.isEmpty()) {
            return;
        }
        text.append(" The ").append(kind);
        if (shared.size() == 1) {
            text.append(' ').append(shared.get(0)).append(" appears in more than one report.");
        } else {
            text.append("s ").append(String.join(", ", shared)).append(" appear in more than one report.");
        }
    }

    private static void appendAlone(StringBuilder text, List<Line> approved) {
        Map<String, Integer> objects = new LinkedHashMap<>();
        Map<String, String> outlet = new LinkedHashMap<>();
        for (Line line : approved) {
            for (String token : line.features().objectTokens()) {
                objects.merge(token, 1, Integer::sum);
                outlet.putIfAbsent(token, line.publisher());
            }
            for (String place : line.features().places()) {
                objects.merge(place, 1, Integer::sum);
                outlet.putIfAbsent(place, line.publisher());
            }
            for (String person : line.features().people()) {
                objects.merge(person, 1, Integer::sum);
                outlet.putIfAbsent(person, line.publisher());
            }
        }
        for (Map.Entry<String, Integer> entry : objects.entrySet()) {
            if (entry.getValue() != 1) {
                continue;
            }
            String publisher = outlet.get(entry.getKey());
            if (publisher == null || publisher.isBlank()) {
                continue;
            }
            text.append(' ')
                    .append(publisher)
                    .append(" alone reports ")
                    .append(entry.getKey())
                    .append('.');
        }
    }

    private static Map<String, Integer> count(List<Line> approved, boolean people, boolean places) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Line line : approved) {
            SetOnce(counts, people ? line.features().people() : line.features().places());
        }
        return counts;
    }

    private static void SetOnce(Map<String, Integer> counts, java.util.Set<String> values) {
        for (String value : values) {
            counts.merge(value, 1, Integer::sum);
        }
    }
}
