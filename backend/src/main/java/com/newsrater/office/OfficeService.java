package com.newsrater.office;

import com.newsrater.config.CongressApi;
import com.newsrater.dto.OfficeHolderDto;
import com.newsrater.dto.OfficeRosterDto;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.IngestFetchException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Seated officeholders from official rosters. A headline never changes a seat.
 * A failed fetch or a short page leaves the last good rows in place.
 */
@Service
public class OfficeService {

    private static final int MAX_CONGRESS_PAGES = 8;

    private static final Logger log = LoggerFactory.getLogger(OfficeService.class);

    private final OfficeStore store;
    private final OfficeFetch fetch;
    private final CongressApi congress;
    private final Clock clock;

    @Autowired
    public OfficeService(OfficeStore store, OfficeFetch fetch, CongressApi congress) {
        this(store, fetch, congress, Clock.systemUTC());
    }

    OfficeService(OfficeStore store, OfficeFetch fetch, CongressApi congress, Clock clock) {
        this.store = store;
        this.fetch = fetch;
        this.congress = congress;
        this.clock = clock;
    }

    public OfficeRosterDto roster() {
        List<OfficeHolderDto> holders = new ArrayList<>();
        for (ParsedHolder holder : store.holders()) {
            holders.add(new OfficeHolderDto(
                    holder.id(),
                    holder.body(),
                    holder.office(),
                    holder.name(),
                    holder.party(),
                    holder.state(),
                    holder.district(),
                    holder.since(),
                    holder.imageUrl()));
        }
        return new OfficeRosterDto(store.latestSync(), holders, OfficeChambers.summarize(holders));
    }

    public void poll() {
        syncCongress();
        syncPage(OfficeKind.EXECUTIVE, OfficeUrls.EXECUTIVE);
        syncPage(OfficeKind.CABINET, OfficeUrls.CABINET);
        syncPage(OfficeKind.COURT, OfficeUrls.COURT);
    }

    /** Keeps the previous rows when the snapshot is not plausible. */
    public void apply(String source, List<ParsedHolder> holders) {
        List<ParsedHolder> unique = dedupe(holders);
        if (!OfficeRosterRules.plausible(source, unique)) {
            log.warn("office.sync {} rejected {}", source, unique.size());
            return;
        }
        store.replace(source, unique, clock.instant());
    }

    private void syncCongress() {
        String key = congress.getApiKey();
        if (key == null || key.isBlank()) {
            log.info("office.sync congress skipped");
            return;
        }
        try {
            List<ParsedHolder> members = new ArrayList<>();
            boolean complete = false;
            for (int page = 0; page < MAX_CONGRESS_PAGES; page++) {
                String url = OfficeUrls.congress(page * OfficeUrls.CONGRESS_PAGE);
                FetchResponse response = fetch.get(url, Map.of("X-Api-Key", key));
                if (response.status() != 200 || response.body() == null || response.body().length == 0) {
                    log.warn("office.sync congress status {}", response.status());
                    return;
                }
                CongressPage parsed = OfficeParsers.parseCongressPage(response.body());
                members.addAll(parsed.members());
                if (!parsed.hasNext() || parsed.members().isEmpty()) {
                    complete = true;
                    break;
                }
            }
            if (!complete) {
                log.warn("office.sync congress incomplete");
                return;
            }
            apply(OfficeKind.CONGRESS, members);
        } catch (IngestFetchException e) {
            log.warn("office.sync congress {}", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("office.sync congress failed");
        }
    }

    private void syncPage(String source, String url) {
        try {
            FetchResponse response = fetch.get(url, Map.of());
            if (response.status() != 200 || response.body() == null || response.body().length == 0) {
                log.warn("office.sync {} status {}", source, response.status());
                return;
            }
            String html = new String(response.body(), StandardCharsets.UTF_8);
            List<ParsedHolder> parsed = switch (source) {
                case OfficeKind.CABINET -> OfficeParsers.parseCabinet(html);
                case OfficeKind.COURT -> OfficeParsers.parseCourt(html);
                default -> OfficeParsers.parseExecutive(html);
            };
            apply(source, parsed);
        } catch (IngestFetchException e) {
            log.warn("office.sync {} {}", source, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("office.sync {} failed", source);
        }
    }

    private static List<ParsedHolder> dedupe(List<ParsedHolder> holders) {
        Map<String, ParsedHolder> unique = new LinkedHashMap<>();
        for (ParsedHolder holder : holders) {
            unique.putIfAbsent(holder.id(), holder);
        }
        return List.copyOf(unique.values());
    }
}
