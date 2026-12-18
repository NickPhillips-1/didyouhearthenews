package com.newsrater.dto;

import java.util.List;

/**
 * Why these articles are together. reasons only lists what stored algorithm evidence supports.
 * The shared lists are intersections of stored token sets. action is the shared action lemma, or null.
 * spanMinutes is the time between the first and last publication, or null.
 */
public record ManagementEvidenceDto(
        String coreHeadline,
        String evidenceSource,
        List<String> reasons,
        List<String> sharedSubjectTerms,
        List<String> sharedPeople,
        List<String> sharedOrganizations,
        List<String> sharedPlaces,
        String action,
        boolean sameAction,
        String firstPublishedAt,
        String lastPublishedAt,
        Long spanMinutes,
        ManagementTechnicalDto technical
) {
}
