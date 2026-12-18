package com.newsrater.dto;

import java.util.List;

/** The executive reading of what is on the site and what clustering has done. */
public record ManagementBriefDto(
        long articlesOnSite,
        long storiesShown,
        long headlinesStored,
        List<ManagementLeanSliceDto> lean,
        List<ManagementShownStoryDto> shown,
        ManagementClusteringDto clustering
) {
}
