package com.newsrater.ingest;

import java.util.List;

/**
 * One fetched document plus the lease fence that may write its cursor.
 * {@code permissionKey} is the grant resolved before this call. The writer does not look up a newer surrogate.
 */
public record PreparedPage(
        String sourceCode,
        String publisherCode,
        long runKey,
        String holder,
        long fenceGeneration,
        Long permissionKey,
        String etag,
        String lastModified,
        String archiveUrl,
        List<PreparedItem> items
) {
    public PreparedPage withItems(List<PreparedItem> next) {
        return new PreparedPage(
                sourceCode, publisherCode, runKey, holder, fenceGeneration, permissionKey,
                etag, lastModified, archiveUrl, next);
    }
}
