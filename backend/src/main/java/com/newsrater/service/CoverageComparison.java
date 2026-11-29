package com.newsrater.service;

import com.newsrater.dto.CoveragePointDto;
import com.newsrater.dto.RatedSourceDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Homepage coverage facts taken from the same articles the bar counts.
 * The summary and the comparison quote fetched reporting. A comparison is
 * included only when two sides open on different facts.
 */
final class CoverageComparison {

    /** Pairs at or above this overlap are the same lede, not a difference. */
    private static final double SAME_STORY_OVERLAP = 0.5;

    private static final Set<String> STOP = Set.of(
            "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
            "has", "have", "had", "its", "his", "her", "their", "they", "them", "but",
            "not", "you", "your", "our", "out", "into", "over", "after", "before",
            "about", "than", "then", "also", "been", "being", "will", "would", "can",
            "could", "may", "might", "said", "says", "just", "more", "most", "some",
            "any", "all", "who", "what", "when", "where", "which", "while", "because");

    private CoverageComparison() {
    }

    /** One sentence from Center when that side was fetched, otherwise the first other side. */
    static String lede(List<Article> articles) {
        Article article = prefer(reported(articles), Bias.Side.CENTER, Bias.Side.LEFT, Bias.Side.RIGHT);
        if (article == null) {
            return null;
        }
        return firstSentence(article.getExcerpt());
    }

    /**
     * Two lead sentences from different sides, in Left / Center / Right order.
     * Empty when fewer than two sides were fetched, or their ledes overlap.
     */
    static List<CoveragePointDto> difference(List<Article> articles) {
        Map<Bias.Side, Article> reported = reported(articles);
        List<Reported> usable = new ArrayList<>();
        for (Bias.Side side : Bias.Side.values()) {
            Article article = reported.get(side);
            if (article == null) {
                continue;
            }
            String sentence = firstSentence(article.getExcerpt());
            Set<String> tokens = tokens(sentence);
            if (tokens.size() < 3) {
                continue;
            }
            usable.add(new Reported(article, sentence, tokens));
        }
        Reported left = null;
        Reported right = null;
        double closest = SAME_STORY_OVERLAP;
        for (int i = 0; i < usable.size(); i++) {
            for (int j = i + 1; j < usable.size(); j++) {
                double overlap = jaccard(usable.get(i).tokens, usable.get(j).tokens);
                if (overlap < closest) {
                    closest = overlap;
                    left = usable.get(i);
                    right = usable.get(j);
                }
            }
        }
        if (left == null || right == null) {
            return List.of();
        }
        List<Reported> pair = left.side().ordinal() <= right.side().ordinal()
                ? List.of(left, right)
                : List.of(right, left);
        List<CoveragePointDto> points = new ArrayList<>();
        for (Reported reportedSide : pair) {
            points.add(new CoveragePointDto(
                    reportedSide.side().name(),
                    reportedSide.article.getOutlet().getName(),
                    reportedSide.sentence,
                    reportedSide.article.getUrl()));
        }
        return List.copyOf(points);
    }

    /** Every rated article, including a failed fetch. Unrated domains are left out. */
    static List<RatedSourceDto> sources(List<Article> articles) {
        if (articles == null) {
            return List.of();
        }
        List<RatedSourceDto> sources = new ArrayList<>();
        for (Article article : articles) {
            Bias.Side side = article.bias().side();
            if (side == null || article.getOutlet() == null) {
                continue;
            }
            sources.add(new RatedSourceDto(side.name(), article.getOutlet().getName()));
        }
        return List.copyOf(sources);
    }

    private static Map<Bias.Side, Article> reported(List<Article> articles) {
        Map<Bias.Side, Article> found = new EnumMap<>(Bias.Side.class);
        if (articles == null) {
            return found;
        }
        for (Article article : articles) {
            if (article.getFetchStatus() != Article.FetchStatus.OK || isBlank(article.getExcerpt())) {
                continue;
            }
            Bias.Side side = article.bias().side();
            if (side == null || article.getOutlet() == null || isBlank(article.getUrl())) {
                continue;
            }
            found.putIfAbsent(side, article);
        }
        return found;
    }

    private static Article prefer(Map<Bias.Side, Article> reported, Bias.Side... order) {
        for (Bias.Side side : order) {
            Article article = reported.get(side);
            if (article != null) {
                return article;
            }
        }
        return null;
    }

    private static String firstSentence(String excerpt) {
        String text = excerpt.trim().replaceAll("\\s+", " ");
        int end = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c == '.' || c == '!' || c == '?') && i >= 40 && sentenceEnd(text, i)) {
                end = i + 1;
                break;
            }
        }
        String sentence = end > 0 ? text.substring(0, end).trim() : text;
        if (sentence.length() > 180) {
            sentence = sentence.substring(0, 180).trim() + "\u2026";
        }
        return sentence;
    }

    /** A period inside "U.S." is not the end of the sentence. */
    private static boolean sentenceEnd(String text, int index) {
        if (index + 1 >= text.length()) {
            return true;
        }
        return Character.isWhitespace(text.charAt(index + 1));
    }

    private static Set<String> tokens(String sentence) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String raw : sentence.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (raw.length() < 3 || STOP.contains(raw)) {
                continue;
            }
            tokens.add(raw);
        }
        return tokens;
    }

    private static double jaccard(Set<String> left, Set<String> right) {
        int shared = 0;
        for (String token : left) {
            if (right.contains(token)) {
                shared++;
            }
        }
        int union = left.size() + right.size() - shared;
        if (union == 0) {
            return 1;
        }
        return (double) shared / union;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record Reported(Article article, String sentence, Set<String> tokens) {
        private Bias.Side side() {
            return article.bias().side();
        }
    }
}
