package com.newsrater.service;

import com.google.common.net.InternetDomainName;
import java.net.URI;
import java.util.Locale;

/** Host normalization and registrable-domain extraction. */
public final class DomainUtil {

    private DomainUtil() {
    }

    /**
     * Lowercased host with one leading {@code www.} removed.
     * This is not the registrable domain: {@code abcnews.go.com} stays {@code abcnews.go.com}.
     */
    public static String publisherHost(String url) {
        try {
            String candidate = url.trim();
            if (!candidate.contains("://")) {
                candidate = "https://" + candidate;
            }
            String host = URI.create(candidate).getHost();
            if (host == null) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException | NullPointerException e) {
            return null;
        }
    }

    /**
     * True when the URL host equals {@code domain} or is a subdomain of it.
     * {@code domain} is compared after the same www-stripping as {@link #publisherHost}.
     */
    public static boolean matchesPublisherDomain(String url, String domain) {
        String host = publisherHost(url);
        String needle = publisherHost(domain);
        if (host == null || needle == null || needle.isBlank()) {
            return false;
        }
        return host.equals(needle) || host.endsWith("." + needle);
    }

    /**
     * Returns the registrable domain for a URL, e.g. {@code www.foxnews.com}
     * and {@code video.foxnews.com} both yield {@code foxnews.com}. Falls back
     * to the lowercased host when the public-suffix lookup cannot classify it.
     * Guava maps both {@code abcnews.go.com} and {@code espn.go.com} to {@code go.com};
     * callers that must keep those hosts apart use {@link #publisherHost} first.
     */
    public static String registrableDomain(String url) {
        String host = publisherHost(url);
        if (host == null) {
            return null;
        }
        try {
            InternetDomainName name = InternetDomainName.from(host);
            if (name.isUnderPublicSuffix()) {
                return name.topPrivateDomain().toString();
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Not a standard domain (e.g. an IP or intranet host); use host as-is.
        }
        return host;
    }
}
