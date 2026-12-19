package com.newsrater.management;

/**
 * How the Needs review inbox orders an item. Priority is the kind of issue and whether a story
 * readers can open is involved. It is not a similarity score and it is not a judgment that the
 * grouping is wrong.
 *
 * <p>A published story ref starts with {@code s} and digits ({@link Refs}). An {@code e} ref is a
 * group with no public story.
 *
 * <ul>
 *   <li>{@code HIGH} — a possible mistaken grouping on a published story, or two stories that may
 *       be the same event when at least one is published.
 *   <li>{@code MEDIUM} — the same kinds of issue before anything is published; a held article whose
 *       candidate story is already published; a news source that is blocking grouped articles.
 *   <li>{@code LOW} — a held article on a group readers cannot open yet; a news source with no
 *       political rating. A missing rating does not change which articles were grouped.
 * </ul>
 */
final class ReviewPriority {

    static final String HIGH = "HIGH";
    static final String MEDIUM = "MEDIUM";
    static final String LOW = "LOW";

    private ReviewPriority() {
    }

    static String of(String category, String leftRef, String rightRef) {
        boolean published = published(leftRef) || published(rightRef);
        return switch (category == null ? "" : category) {
            case "MAY_BE_WRONG" -> published ? HIGH : MEDIUM;
            case "POSSIBLE_DUPLICATES" -> published ? HIGH : MEDIUM;
            case "MAY_BELONG_TOGETHER" -> published ? MEDIUM : LOW;
            case "WAITING_FOR_APPROVAL" -> MEDIUM;
            case "NEEDS_RATING" -> LOW;
            default -> LOW;
        };
    }

    /** 0 is first in the inbox. */
    static int rank(String priority) {
        return switch (priority == null ? "" : priority) {
            case HIGH -> 0;
            case MEDIUM -> 1;
            default -> 2;
        };
    }

    static boolean published(String ref) {
        if (ref == null || ref.length() < 2 || ref.charAt(0) != 's') {
            return false;
        }
        for (int i = 1; i < ref.length(); i++) {
            if (!Character.isDigit(ref.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
