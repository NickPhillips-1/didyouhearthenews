package com.newsrater.model;

import java.util.Locale;

/** Stored as {@code choose}, {@code ready}, or {@code done}. */
public enum Onboarding {
    CHOOSE, READY, DONE;

    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Onboarding fromWire(String value) {
        return Onboarding.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
