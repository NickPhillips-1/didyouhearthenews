package com.newsrater.office;

import java.util.List;

/** Checked-in roster used when the table is empty and the live poll is off. */
public final class OfficeCatalog {

    private OfficeCatalog() {
    }

    public static List<ParsedHolder> seed() {
        return List.of(
                new ParsedHolder(
                        OfficeKind.PRESIDENT_ID,
                        OfficeKind.EXECUTIVE,
                        OfficeKind.PRESIDENT,
                        "President",
                        "Donald J. Trump",
                        null, null, null, null, null),
                new ParsedHolder(
                        OfficeKind.VICE_PRESIDENT_ID,
                        OfficeKind.EXECUTIVE,
                        OfficeKind.VICE_PRESIDENT,
                        "Vice President",
                        "JD Vance",
                        null, null, null, null, null),
                new ParsedHolder(
                        OfficeKind.cabinetId("Secretary of State"),
                        OfficeKind.CABINET,
                        OfficeKind.CABINET,
                        "Secretary of State",
                        "Marco Rubio",
                        null, null, null, null, null),
                new ParsedHolder(
                        OfficeKind.courtId("John G. Roberts, Jr."),
                        OfficeKind.COURT,
                        OfficeKind.SUPREME_COURT,
                        "Chief Justice",
                        "John G. Roberts, Jr.",
                        null, null, null, null, null),
                new ParsedHolder(
                        "S000148",
                        OfficeKind.CONGRESS,
                        OfficeKind.SENATE,
                        "Senator",
                        "Charles E. Schumer",
                        "Democratic",
                        "New York",
                        null, null, null),
                new ParsedHolder(
                        "J000299",
                        OfficeKind.CONGRESS,
                        OfficeKind.HOUSE,
                        "Representative",
                        "Mike Johnson",
                        "Republican",
                        "Louisiana",
                        "4",
                        null, null));
    }
}
