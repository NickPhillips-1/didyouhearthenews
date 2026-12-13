package com.newsrater.office;

import java.util.List;

/** A snapshot that is too small, or missing a required seat, does not replace the last good roster. */
public final class OfficeRosterRules {

    static final int MIN_CONGRESS = 400;

    private OfficeRosterRules() {
    }

    public static boolean plausible(String source, List<ParsedHolder> holders) {
        return switch (source) {
            case OfficeKind.CONGRESS -> holders.size() >= MIN_CONGRESS
                    && holders.stream().allMatch(holder ->
                    OfficeKind.SENATE.equals(holder.body()) || OfficeKind.HOUSE.equals(holder.body()));
            case OfficeKind.EXECUTIVE -> hasId(holders, OfficeKind.PRESIDENT_ID)
                    && hasId(holders, OfficeKind.VICE_PRESIDENT_ID);
            case OfficeKind.CABINET -> holders.stream()
                    .anyMatch(holder -> "Secretary of State".equals(holder.office()));
            case OfficeKind.COURT -> holders.size() == 9
                    && holders.stream().filter(holder -> "Chief Justice".equals(holder.office())).count() == 1;
            default -> false;
        };
    }

    private static boolean hasId(List<ParsedHolder> holders, String id) {
        return holders.stream().anyMatch(holder -> id.equals(holder.id()));
    }
}
