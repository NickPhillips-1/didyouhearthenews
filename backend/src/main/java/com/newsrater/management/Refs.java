package com.newsrater.management;

/**
 * Story refs on the wire: {@code s<story_key>} for a story in {@code PUBLIC.dim_story},
 * {@code e<event_key>} for a group with no public story.
 */
final class Refs {

    private Refs() {
    }

    static String story(long storyKey) {
        return "s" + storyKey;
    }

    static String event(long eventKey) {
        return "e" + eventKey;
    }

    /** Null when the ref is not {@code s<digits>} or {@code e<digits>}. */
    static Ref parse(String ref) {
        if (ref == null || ref.length() < 2) {
            return null;
        }
        char kind = Character.toLowerCase(ref.charAt(0));
        if (kind != 's' && kind != 'e') {
            return null;
        }
        String digits = ref.substring(1);
        if (digits.length() > 18 || !digits.chars().allMatch(Character::isDigit)) {
            return null;
        }
        return new Ref(kind == 's', Long.parseLong(digits));
    }

    record Ref(boolean story, long key) {
    }
}
