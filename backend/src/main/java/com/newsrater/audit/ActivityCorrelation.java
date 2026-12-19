package com.newsrater.audit;

import java.util.UUID;

/**
 * The id of the work currently on this thread: one clustering pass, or one ingest poll.
 * Empty when the caller is not inside that work. Historical rows stay null.
 */
public final class ActivityCorrelation {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private ActivityCorrelation() {
    }

    public static String mint(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    public static String get() {
        return CURRENT.get();
    }

    /** Installs {@code next} and returns whatever was current, including null. */
    public static String swap(String next) {
        String previous = CURRENT.get();
        if (next == null || next.isBlank()) {
            CURRENT.remove();
        } else {
            CURRENT.set(next);
        }
        return previous;
    }

    public static void restore(String previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
