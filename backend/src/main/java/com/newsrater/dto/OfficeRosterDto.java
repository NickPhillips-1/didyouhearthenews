package com.newsrater.dto;

import java.time.Instant;
import java.util.List;

/** The seated roster. {@code syncedAt} is null before the first snapshot. */
public record OfficeRosterDto(
        Instant syncedAt,
        List<OfficeHolderDto> holders,
        List<OfficeChamberDto> chambers
) {
}
