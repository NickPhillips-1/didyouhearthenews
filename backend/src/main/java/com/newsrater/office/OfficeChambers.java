package com.newsrater.office;

import com.newsrater.dto.OfficeChamberDto;
import com.newsrater.dto.OfficeHolderDto;
import com.newsrater.dto.OfficePartyCountDto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Chamber arithmetic for the seated roster. A partial snapshot does not become
 * a majority or a list of vacant seats. Party is the roster label. Caucus is not inferred.
 */
public final class OfficeChambers {

    static final int SENATE_SEATS = 100;
    static final int HOUSE_SEATS = 435;
    static final int SENATE_COMPLETE = 90;
    static final int HOUSE_COMPLETE = 400;

    private OfficeChambers() {
    }

    public static List<OfficeChamberDto> summarize(List<OfficeHolderDto> holders) {
        List<OfficeHolderDto> people = holders == null ? List.of() : holders;
        return List.of(
                chamber(OfficeKind.SENATE, SENATE_SEATS, SENATE_COMPLETE, voting(people, OfficeKind.SENATE), List.of()),
                chamber(
                        OfficeKind.HOUSE,
                        HOUSE_SEATS,
                        HOUSE_COMPLETE,
                        voting(people, OfficeKind.HOUSE),
                        nonVoting(people)));
    }

    private static OfficeChamberDto chamber(
            String body,
            int votingSeats,
            int completeAt,
            List<OfficeHolderDto> seated,
            List<OfficeHolderDto> others
    ) {
        int seatedVoting = seated.size();
        boolean complete = seatedVoting >= completeAt && seatedVoting <= votingSeats;
        int vacant = complete ? votingSeats - seatedVoting : 0;
        int threshold = votingSeats / 2 + 1;
        List<OfficePartyCountDto> parties = counts(seated);
        String majority = complete ? majority(parties, threshold) : null;
        return new OfficeChamberDto(
                body,
                votingSeats,
                seatedVoting,
                vacant,
                others.size(),
                complete,
                majority,
                threshold,
                parties,
                counts(others));
    }

    private static List<OfficeHolderDto> voting(List<OfficeHolderDto> holders, String body) {
        List<OfficeHolderDto> people = new ArrayList<>();
        for (OfficeHolderDto holder : holders) {
            if (!body.equals(holder.body())) {
                continue;
            }
            if (OfficeKind.HOUSE.equals(body) && !"Representative".equals(holder.office())) {
                continue;
            }
            people.add(holder);
        }
        return people;
    }

    private static List<OfficeHolderDto> nonVoting(List<OfficeHolderDto> holders) {
        List<OfficeHolderDto> people = new ArrayList<>();
        for (OfficeHolderDto holder : holders) {
            if (OfficeKind.HOUSE.equals(holder.body()) && !"Representative".equals(holder.office())) {
                people.add(holder);
            }
        }
        return people;
    }

    private static String majority(List<OfficePartyCountDto> parties, int threshold) {
        String lead = null;
        for (OfficePartyCountDto party : parties) {
            if (party.count() < threshold) {
                continue;
            }
            if (lead != null) {
                return null;
            }
            lead = party.party();
        }
        return lead;
    }

    private static List<OfficePartyCountDto> counts(List<OfficeHolderDto> people) {
        Map<String, Integer> totals = new HashMap<>();
        for (OfficeHolderDto person : people) {
            totals.merge(party(person.party()), 1, Integer::sum);
        }
        return totals.entrySet().stream()
                .map(entry -> new OfficePartyCountDto(entry.getKey(), entry.getValue()))
                .sorted(Comparator
                        .comparingInt((OfficePartyCountDto count) -> chartOrder(count.party()))
                        .thenComparing(OfficePartyCountDto::party))
                .toList();
    }

    private static String party(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Not listed";
        }
        return raw.trim();
    }

    /** Democrats on the left, Republicans on the right, every other label between them. */
    private static int chartOrder(String party) {
        if ("Democratic".equals(party)) {
            return 0;
        }
        if ("Republican".equals(party)) {
            return 2;
        }
        return 1;
    }
}
