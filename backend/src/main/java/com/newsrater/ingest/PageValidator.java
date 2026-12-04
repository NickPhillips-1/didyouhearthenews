package com.newsrater.ingest;

import com.newsrater.model.DateKeys;
import com.newsrater.service.DomainUtil;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Cheap checks that run before the page transaction so a bad item is a REJECT, not a rollback. */
public final class PageValidator {

    private PageValidator() {
    }

    public static PreparedPage validate(PreparedPage page) {
        List<PreparedItem> items = new ArrayList<>();
        int rejects = 0;
        for (PreparedItem item : page.items()) {
            PreparedItem checked = check(item, page.requireHost(), page.requirePath());
            if (checked.rejected() && (checked.dedupKey() == null || checked.dedupKey().isBlank())) {
                checked = checked.withDedup("urn:ingest:reject:" + rejects);
                rejects++;
            }
            items.add(checked);
        }
        return page.withItems(List.copyOf(items));
    }

    private static PreparedItem check(PreparedItem item, String requireHost, String requirePath) {
        if (item.rejected()) {
            return item;
        }
        if (item.dedupKey() == null || item.dedupKey().isBlank()) {
            return item.reject(RejectCodes.MISSING_IDENTITY);
        }
        if (item.canonicalUrl() != null && !acceptableUrl(item.canonicalUrl())) {
            return item.reject(RejectCodes.BROKEN_URL);
        }
        if (requiresHostAndPath(requireHost, requirePath)
                && !hostAndPath(item.canonicalUrl(), requireHost, requirePath)) {
            return item.reject(RejectCodes.HOST_PATH);
        }
        if (!DateKeys.inCatalog(item.publishedAt())) {
            return item.reject(RejectCodes.DATE_OUT_OF_RANGE);
        }
        return item;
    }

    private static boolean requiresHostAndPath(String host, String path) {
        return host != null && !host.isBlank() && path != null && !path.isBlank();
    }

    /** Host equals {@code requireHost} or is a subdomain of it, and the path starts with {@code requirePath}. */
    private static boolean hostAndPath(String url, String requireHost, String requirePath) {
        if (url == null || url.isBlank()) {
            return false;
        }
        if (!DomainUtil.matchesPublisherDomain(url, requireHost)) {
            return false;
        }
        try {
            String path = URI.create(url.trim()).getPath();
            return path != null && path.startsWith(requirePath);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    static boolean acceptableUrl(String url) {
        if (url.length() > 2000) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            return uri.getHost() != null
                    && scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
