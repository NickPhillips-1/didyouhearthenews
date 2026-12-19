package com.newsrater.dto;

import java.util.List;

/**
 * The result of checking a news source before it is saved, or of testing a feed.
 * errors are codes. articles is empty when the check failed. duplicate is true when the
 * website or the name matches a news source already on file.
 */
public record ManagementSourcePreviewDto(
        boolean ok,
        String website,
        String feedUrl,
        List<String> errors,
        Integer status,
        boolean duplicate,
        List<ManagementSourceArticlePreviewDto> articles
) {
}
