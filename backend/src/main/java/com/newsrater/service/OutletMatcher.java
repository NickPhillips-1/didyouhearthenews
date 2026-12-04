package com.newsrater.service;

import com.newsrater.model.Outlet;
import com.newsrater.repository.OutletRepository;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Resolves a URL to a catalog outlet. The full host is tried before the registrable domain. */
@Service
public class OutletMatcher {

    private final OutletRepository outlets;

    public OutletMatcher(OutletRepository outlets) {
        this.outlets = outlets;
    }

    /**
     * The outlet for this URL, or empty when the domain is untracked.
     * {@code abcnews.go.com} matches that catalog row. {@code espn.go.com} does not, and {@code go.com} is not used.
     */
    public Optional<Outlet> match(String url) {
        String host = DomainUtil.publisherHost(url);
        if (host == null) {
            return Optional.empty();
        }
        Optional<Outlet> exact = outlets.findByDomain(host);
        if (exact.isPresent()) {
            return exact;
        }
        String registrable = DomainUtil.registrableDomain(url);
        if (registrable == null || registrable.equals(host)) {
            return Optional.empty();
        }
        return outlets.findByDomain(registrable);
    }
}
