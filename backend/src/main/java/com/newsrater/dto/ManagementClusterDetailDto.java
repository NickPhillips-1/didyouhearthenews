package com.newsrater.dto;

import java.util.List;

public record ManagementClusterDetailDto(
        ManagementClusterDto cluster,
        List<ManagementMemberDto> articles,
        String previousSummary
) {
}
