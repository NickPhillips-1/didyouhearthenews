package com.newsrater.service;

import java.net.URI;
import java.util.Locale;

/** Axios and similar city desks use a {@code /local/} path segment. They stay out of the national politics corpus. */
public final class LocalDesk {

    private LocalDesk() {
    }

    public static boolean excludedUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            String path = URI.create(url.trim()).getPath();
            if (path == null || path.isEmpty()) {
                return false;
            }
            for (String part : path.split("/")) {
                if ("local".equals(part.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return false;
    }
}