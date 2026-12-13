package com.newsrater.dto;

import java.util.List;

/**
 * Senate or House counts for the current snapshot.
 * {@code majorityParty} is set only when the chamber is complete and one party
 * holds at least half the voting seats plus one. Caucus is not part of this record.
 * {@code vacant} is zero unless the chamber is complete.
 */
public record OfficeChamberDto(
        String body,
        int votingSeats,
        int seatedVoting,
        int vacant,
        int nonVoting,
        boolean complete,
        String majorityParty,
        int majorityThreshold,
        List<OfficePartyCountDto> parties,
        List<OfficePartyCountDto> nonVotingParties
) {
}
