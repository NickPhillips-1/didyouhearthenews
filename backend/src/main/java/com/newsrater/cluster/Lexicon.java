package com.newsrater.cluster;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Checked-in people, places with containment, institutions, and verb lemmas. */
@Component
public class Lexicon {

    static final Set<String> STOP = Set.of(
            "a", "an", "the", "of", "on", "to", "and", "in", "for", "by", "as", "while",
            "its", "with", "from", "at", "into", "over", "after", "across",
            "is", "how", "be", "this", "too", "way",
            "new", "ahead", "faces", "reality", "all",
            "s", "t",
            "are", "it", "what", "that", "his", "her", "their", "will", "has", "have",
            "was", "were", "not", "but", "or", "who", "says", "said", "can", "may",
            "up", "out", "about", "your", "they", "he", "she", "we", "you",
            "do", "did", "does", "been", "being", "than", "then", "just", "more", "most",
            "other", "no", "now", "even", "before", "them", "our", "me", "my", "so", "if",
            "could", "former", "us", "i", "any", "every", "some", "only", "also",
            "would", "should", "back", "next");

    static final Set<String> TITLES = Set.of(
            "president", "senator", "justice", "governor", "representative");

    private final List<Phrase> people;
    private final List<Phrase> places;
    private final List<Phrase> institutions;
    private final Map<String, String> lemmas;
    private final Map<String, String> placeParents;

    public Lexicon() {
        this.people = phrases("cluster/people.txt");
        PlaceList loaded = placeList("cluster/places.txt");
        this.places = loaded.phrases;
        this.placeParents = loaded.parents;
        this.institutions = phrases("cluster/institutions.txt");
        this.lemmas = verbs("cluster/verbs.txt");
    }

    public String normalize(String headline) {
        if (headline == null) {
            return "";
        }
        String folded = headline.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ");
        return folded.trim().replaceAll(" +", " ");
    }

    public List<String> tokens(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        for (String token : normalized.split(" ")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    public List<String> matchPeople(List<String> tokens, boolean[] consumed) {
        return match(tokens, people, consumed);
    }

    public List<String> matchPlaces(List<String> tokens, boolean[] consumed) {
        return match(tokens, places, consumed);
    }

    public List<String> matchInstitutions(List<String> tokens, boolean[] consumed) {
        return match(tokens, institutions, consumed);
    }

    public String lemma(List<String> tokens, boolean[] consumed) {
        for (int i = 0; i < tokens.size(); i++) {
            if (consumed != null && consumed[i]) {
                continue;
            }
            String lemma = lemmas.get(tokens.get(i));
            if (lemma != null) {
                if (consumed != null) {
                    consumed[i] = true;
                }
                return lemma;
            }
        }
        return null;
    }

    public boolean samePlace(Set<String> left, Set<String> right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return true;
        }
        for (String place : left) {
            boolean related = false;
            for (String other : right) {
                if (contains(place, other) || contains(other, place)) {
                    related = true;
                    break;
                }
            }
            if (!related) {
                return false;
            }
        }
        return true;
    }

    public boolean contains(String ancestor, String descendant) {
        if (ancestor == null || descendant == null) {
            return false;
        }
        if (ancestor.equals(descendant)) {
            return true;
        }
        String parent = placeParents.get(descendant);
        int guard = 0;
        while (parent != null && guard++ < 8) {
            if (parent.equals(ancestor)) {
                return true;
            }
            parent = placeParents.get(parent);
        }
        return false;
    }

    private static List<String> match(List<String> tokens, List<Phrase> phrases, boolean[] consumed) {
        boolean[] marks = consumed == null ? new boolean[tokens.size()] : consumed;
        List<String> found = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            if (marks[i]) {
                continue;
            }
            Phrase hit = null;
            for (Phrase phrase : phrases) {
                if (i + phrase.words.size() <= tokens.size() && fits(marks, i, phrase.words.size())
                        && phrase.matches(tokens, i)) {
                    hit = phrase;
                    break;
                }
            }
            if (hit == null) {
                continue;
            }
            for (int k = 0; k < hit.words.size(); k++) {
                marks[i + k] = true;
            }
            found.add(hit.text);
            i += hit.words.size() - 1;
        }
        return found;
    }

    private static boolean fits(boolean[] consumed, int start, int length) {
        for (int i = 0; i < length; i++) {
            if (consumed[start + i]) {
                return false;
            }
        }
        return true;
    }

    private static List<Phrase> phrases(String resource) {
        List<Phrase> phrases = new ArrayList<>();
        for (String line : lines(resource)) {
            phrases.add(new Phrase(line));
        }
        phrases.sort(Comparator.comparingInt((Phrase phrase) -> phrase.words.size()).reversed());
        return List.copyOf(phrases);
    }

    private static PlaceList placeList(String resource) {
        List<Phrase> phrases = new ArrayList<>();
        Map<String, String> parents = new HashMap<>();
        for (String line : lines(resource)) {
            String[] parts = line.split("\\|");
            String child = parts[0].trim();
            phrases.add(new Phrase(child));
            if (parts.length > 1 && !parts[1].isBlank()) {
                parents.put(child, parts[1].trim());
            }
        }
        phrases.sort(Comparator.comparingInt((Phrase phrase) -> phrase.words.size()).reversed());
        return new PlaceList(List.copyOf(phrases), Map.copyOf(parents));
    }

    private static Map<String, String> verbs(String resource) {
        Map<String, String> lemmas = new HashMap<>();
        for (String line : lines(resource)) {
            String[] parts = line.split(" ");
            if (parts.length >= 2) {
                lemmas.put(parts[0], parts[1]);
            }
        }
        return Map.copyOf(lemmas);
    }

    private static List<String> lines(String resource) {
        InputStream stream = Lexicon.class.getClassLoader().getResourceAsStream(resource);
        if (stream == null) {
            throw new IllegalStateException("missing lexicon " + resource);
        }
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim().toLowerCase(Locale.ROOT);
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                lines.add(trimmed);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("could not read " + resource, ex);
        }
        return lines;
    }

    public static final class Phrase {
        final String text;
        final List<String> words;

        Phrase(String text) {
            this.text = text.trim();
            this.words = List.copyOf(Arrays(text));
        }

        boolean matches(List<String> tokens, int start) {
            if (start + words.size() > tokens.size()) {
                return false;
            }
            for (int i = 0; i < words.size(); i++) {
                if (!words.get(i).equals(tokens.get(start + i))) {
                    return false;
                }
            }
            return true;
        }

        private static List<String> Arrays(String text) {
            List<String> words = new ArrayList<>();
            for (String word : text.trim().split(" ")) {
                if (!word.isEmpty()) {
                    words.add(word);
                }
            }
            return words;
        }
    }

    private record PlaceList(List<Phrase> phrases, Map<String, String> parents) {
    }

    public static Set<String> setOf(List<String> values) {
        return Set.copyOf(new LinkedHashSet<>(values));
    }
}
