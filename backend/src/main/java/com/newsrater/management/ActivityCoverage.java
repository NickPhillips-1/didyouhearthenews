package com.newsrater.management;

/**
 * The stored political-coverage snapshot on an activity row. Percents and counts are the values
 * written at the time. A snapshot without counts cannot prove that nothing changed.
 */
final class ActivityCoverage {

    private ActivityCoverage() {
    }

    record Snapshot(
            int leftPct,
            int centerPct,
            int rightPct,
            int left,
            int leanLeft,
            int center,
            int leanRight,
            int right,
            int untracked,
            int tracked,
            boolean counts) {
    }

    static String encode(
            int leftPct,
            int centerPct,
            int rightPct,
            int left,
            int leanLeft,
            int center,
            int leanRight,
            int right,
            int untracked,
            int tracked) {
        return "p:" + leftPct + "," + centerPct + "," + rightPct
                + ";n:" + left + "," + leanLeft + "," + center + "," + leanRight + "," + right
                + ";u:" + untracked
                + ";t:" + tracked;
    }

    /** True only when both sides were stored in full and every stored number is the same. */
    static boolean unchanged(String previous, String updated) {
        Snapshot before = parse(previous);
        Snapshot after = parse(updated);
        if (before == null || after == null || !before.counts() || !after.counts()) {
            return false;
        }
        return before.leftPct() == after.leftPct()
                && before.centerPct() == after.centerPct()
                && before.rightPct() == after.rightPct()
                && before.left() == after.left()
                && before.leanLeft() == after.leanLeft()
                && before.center() == after.center()
                && before.leanRight() == after.leanRight()
                && before.right() == after.right()
                && before.untracked() == after.untracked()
                && before.tracked() == after.tracked();
    }

    static Snapshot parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        if (text.startsWith("p:")) {
            return parseEncoded(text);
        }
        String[] legacy = text.split("/");
        if (legacy.length == 3 && digits(legacy[0]) && digits(legacy[1]) && digits(legacy[2])) {
            return new Snapshot(
                    Integer.parseInt(legacy[0]), Integer.parseInt(legacy[1]), Integer.parseInt(legacy[2]),
                    0, 0, 0, 0, 0, 0, 0, false);
        }
        return null;
    }

    private static Snapshot parseEncoded(String text) {
        Integer leftPct = null;
        Integer centerPct = null;
        Integer rightPct = null;
        int left = 0;
        int leanLeft = 0;
        int center = 0;
        int leanRight = 0;
        int right = 0;
        int untracked = 0;
        int tracked = 0;
        boolean counts = false;
        for (String part : text.split(";")) {
            int colon = part.indexOf(':');
            if (colon < 1) {
                return null;
            }
            String kind = part.substring(0, colon);
            String[] numbers = part.substring(colon + 1).split(",");
            if ("p".equals(kind) && numbers.length == 3 && digits(numbers[0]) && digits(numbers[1]) && digits(numbers[2])) {
                leftPct = Integer.parseInt(numbers[0]);
                centerPct = Integer.parseInt(numbers[1]);
                rightPct = Integer.parseInt(numbers[2]);
            } else if ("n".equals(kind) && numbers.length == 5 && allDigits(numbers)) {
                left = Integer.parseInt(numbers[0]);
                leanLeft = Integer.parseInt(numbers[1]);
                center = Integer.parseInt(numbers[2]);
                leanRight = Integer.parseInt(numbers[3]);
                right = Integer.parseInt(numbers[4]);
                counts = true;
            } else if ("u".equals(kind) && numbers.length == 1 && digits(numbers[0])) {
                untracked = Integer.parseInt(numbers[0]);
            } else if ("t".equals(kind) && numbers.length == 1 && digits(numbers[0])) {
                tracked = Integer.parseInt(numbers[0]);
            }
        }
        if (leftPct == null || centerPct == null || rightPct == null) {
            return null;
        }
        return new Snapshot(leftPct, centerPct, rightPct, left, leanLeft, center, leanRight, right, untracked, tracked, counts);
    }

    private static boolean allDigits(String[] numbers) {
        for (String number : numbers) {
            if (!digits(number)) {
                return false;
            }
        }
        return true;
    }

    private static boolean digits(String text) {
        if (text == null || text.isEmpty() || text.length() > 9) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
