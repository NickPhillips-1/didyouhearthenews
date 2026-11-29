package com.newsrater.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** UTC {@code YYYYMMDD} keys shared by the briefing star and ingest. */
public final class DateKeys {

    public static final LocalDate FIRST = LocalDate.of(1900, 1, 1);
    public static final LocalDate LAST = LocalDate.of(2100, 12, 31);
    public static final int MIN = 19000101;
    public static final int MAX = 21001231;

    private DateKeys() {
    }

    public static int toKey(Instant instant) {
        LocalDate date = instant.atZone(ZoneOffset.UTC).toLocalDate();
        return date.getYear() * 10_000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /** Null is allowed. An instant outside 1900-01-01 through 2100-12-31 is not. */
    public static boolean inCatalog(Instant instant) {
        if (instant == null) {
            return true;
        }
        int key = toKey(instant);
        return key >= MIN && key <= MAX;
    }
}
