package com.newsrater.office;

import java.text.Normalizer;
import java.util.Locale;

/** Source names and bodies stored for the roster. */
public final class OfficeKind {

    public static final String CONGRESS = "CONGRESS";
    public static final String EXECUTIVE = "EXECUTIVE";
    public static final String CABINET = "CABINET";
    public static final String COURT = "COURT";

    public static final String PRESIDENT = "PRESIDENT";
    public static final String VICE_PRESIDENT = "VICE_PRESIDENT";
    public static final String SUPREME_COURT = "SUPREME_COURT";
    public static final String SENATE = "SENATE";
    public static final String HOUSE = "HOUSE";

    public static final String PRESIDENT_ID = "president";
    public static final String VICE_PRESIDENT_ID = "vice-president";

    private OfficeKind() {
    }

    public static String cabinetId(String office) {
        return "cabinet/" + slug(office);
    }

    public static String courtId(String name) {
        return "court/" + slug(name);
    }

    static String slug(String value) {
        String folded = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return folded.toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }
}
