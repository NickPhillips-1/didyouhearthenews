package com.newsrater.office;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.newsrater.config.CongressApi;
import com.newsrater.dto.OfficeRosterDto;
import com.newsrater.ingest.IngestTestBox;
import com.newsrater.ingest.fetch.FetchResponse;
import com.newsrater.ingest.fetch.IngestFetchException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class OfficeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T15:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void aLaterSnapshotReplacesWhoHoldsTheSeat() {
        OfficeStore store = store();
        OfficeService service = service(store, (url, headers) -> {
            throw new AssertionError(url);
        });

        service.apply(OfficeKind.CONGRESS, congress(400, null, null));
        assertThat(service.roster().holders()).hasSize(400);

        service.apply(OfficeKind.CONGRESS, congress(399, null, null));
        assertThat(service.roster().holders()).hasSize(400);

        List<ParsedHolder> swapped = congress(400, "A000000", "B000001");
        service.apply(OfficeKind.CONGRESS, swapped);
        OfficeRosterDto roster = service.roster();
        assertThat(roster.holders()).hasSize(400);
        assertThat(roster.holders()).extracting(holder -> holder.name())
                .contains("New Member")
                .doesNotContain("Member 0");

        service.apply(OfficeKind.CONGRESS, renamed(swapped, "B000001", "Renamed Member"));
        assertThat(service.roster().holders()).extracting(holder -> holder.name()).contains("Renamed Member");
    }

    @Test
    void aSeatChangesWhenTheOfficialNameChanges() {
        OfficeStore store = store();
        OfficeService service = service(store, (url, headers) -> {
            throw new AssertionError(url);
        });
        service.apply(OfficeKind.EXECUTIVE, OfficeParsers.parseExecutive(text("/office/executive.html")));

        String replaced = text("/office/executive.html").replace("Donald J. Trump", "Jane Q. Public");
        service.apply(OfficeKind.EXECUTIVE, OfficeParsers.parseExecutive(replaced));

        assertThat(service.roster().holders()).extracting(holder -> holder.name())
                .containsExactly("Jane Q. Public", "JD Vance");
    }

    @Test
    void aFailedOrShortSourceDoesNotDeleteHolders() {
        OfficeStore store = store();
        CongressApi congress = new CongressApi();
        congress.setApiKey("test-key");
        OfficeService seeded = new OfficeService(store, (url, headers) -> {
            throw new AssertionError(url);
        }, congress, Clock.fixed(NOW, ZoneOffset.UTC));
        seeded.apply(OfficeKind.CONGRESS, congress(400, null, null));
        seeded.apply(OfficeKind.EXECUTIVE, OfficeParsers.parseExecutive(text("/office/executive.html")));
        seeded.apply(OfficeKind.CABINET, OfficeParsers.parseCabinet(text("/office/cabinet.html")));
        seeded.apply(OfficeKind.COURT, OfficeParsers.parseCourt(text("/office/court.html")));
        int before = store.holders().size();

        OfficeService failing = new OfficeService(store, (url, headers) -> {
            throw new IngestFetchException("fetch-failed");
        }, congress, Clock.fixed(NOW, ZoneOffset.UTC));
        failing.poll();
        assertThat(store.holders()).hasSize(before);
        assertThat(store.holders()).extracting(ParsedHolder::name).contains("Donald J. Trump", "Member 0");

        OfficeService shortPage = new OfficeService(store, (url, headers) -> {
            if (url.contains("api.congress.gov")) {
                return new FetchResponse(200, congressPage(0, 3, false), null, null, url);
            }
            if (url.equals(OfficeUrls.EXECUTIVE)) {
                return html(url, "/office/executive-no-president.html");
            }
            if (url.equals(OfficeUrls.CABINET)) {
                return html(url, "/office/cabinet-no-state.html");
            }
            return html(url, "/office/court-short.html");
        }, congress, Clock.fixed(NOW, ZoneOffset.UTC));
        shortPage.poll();

        assertThat(store.holders()).hasSize(before);
        assertThat(store.holders()).extracting(ParsedHolder::name)
                .contains("Donald J. Trump", "Marco Rubio", "John G. Roberts, Jr.", "Member 0");
    }

    @Test
    void congressPagesCombineAndAMissingKeySkipsCongress() throws Exception {
        OfficeStore store = store();
        CongressApi congress = new CongressApi();
        congress.setApiKey("test-key");
        OfficeService service = new OfficeService(store, (url, headers) -> {
            if (url.contains("offset=0")) {
                assertThat(headers).containsEntry("X-Api-Key", "test-key");
                return new FetchResponse(200, congressPage(0, 250, true), null, null, url);
            }
            if (url.contains("offset=250")) {
                assertThat(headers).containsEntry("X-Api-Key", "test-key");
                return new FetchResponse(200, congressPage(250, 150, false), null, null, url);
            }
            if (url.equals(OfficeUrls.EXECUTIVE)) {
                return html(url, "/office/executive.html");
            }
            if (url.equals(OfficeUrls.CABINET)) {
                return html(url, "/office/cabinet.html");
            }
            if (url.equals(OfficeUrls.COURT)) {
                return html(url, "/office/court.html");
            }
            throw new AssertionError(url);
        }, congress, Clock.fixed(NOW, ZoneOffset.UTC));

        service.poll();

        assertThat(store.holders()).filteredOn(holder -> OfficeKind.CONGRESS.equals(holder.source())).hasSize(400);
        assertThat(store.holders()).extracting(ParsedHolder::name)
                .contains("Sam0 Doe", "Donald J. Trump", "Marco Rubio", "John G. Roberts, Jr.");
        String json = JSON.writeValueAsString(service.roster().holders().get(0));
        assertThat(json).doesNotContain("leftPct", "bias");

        CongressApi missing = new CongressApi();
        OfficeService noKey = new OfficeService(store, (url, headers) -> {
            if (url.contains("api.congress.gov")) {
                throw new AssertionError(url);
            }
            return new FetchResponse(503, new byte[0], null, null, url);
        }, missing, Clock.fixed(NOW, ZoneOffset.UTC));
        noKey.poll();
        assertThat(store.holders()).filteredOn(holder -> OfficeKind.CONGRESS.equals(holder.source())).hasSize(400);
    }

    @Test
    void seedFillsOnlyAnEmptyTable() {
        OfficeStore store = store();
        assertThat(store.seedIfEmpty(OfficeCatalog.seed(), NOW)).isEqualTo(6);
        assertThat(store.seedIfEmpty(OfficeCatalog.seed(), NOW)).isZero();
        assertThat(store.holders()).extracting(ParsedHolder::name).contains("Charles E. Schumer", "Mike Johnson");
    }

    private static OfficeService service(OfficeStore store, OfficeFetch fetch) {
        return new OfficeService(store, fetch, new CongressApi(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static OfficeStore store() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        return new OfficeStore(new JdbcTemplate(dataSource));
    }

    private static List<ParsedHolder> congress(int count, String removeId, String addId) {
        List<ParsedHolder> holders = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = String.format("A%06d", i);
            boolean senate = i % 5 == 0;
            holders.add(new ParsedHolder(
                    id,
                    OfficeKind.CONGRESS,
                    senate ? OfficeKind.SENATE : OfficeKind.HOUSE,
                    senate ? "Senator" : "Representative",
                    "Member " + i,
                    "Democratic",
                    "Ohio",
                    senate ? null : "1",
                    "2025",
                    null));
        }
        if (removeId != null) {
            holders.removeIf(holder -> holder.id().equals(removeId));
            holders.add(new ParsedHolder(
                    addId,
                    OfficeKind.CONGRESS,
                    OfficeKind.SENATE,
                    "Senator",
                    "New Member",
                    "Republican",
                    "Ohio",
                    null,
                    "2026",
                    null));
        }
        return holders;
    }

    private static List<ParsedHolder> renamed(List<ParsedHolder> holders, String id, String name) {
        List<ParsedHolder> copy = new ArrayList<>();
        for (ParsedHolder holder : holders) {
            if (holder.id().equals(id)) {
                copy.add(new ParsedHolder(
                        holder.id(), holder.source(), holder.body(), holder.office(), name,
                        holder.party(), holder.state(), holder.district(), holder.since(), holder.imageUrl()));
            } else {
                copy.add(holder);
            }
        }
        return copy;
    }

    private static byte[] congressPage(int from, int count, boolean hasNext) {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode members = root.putArray("members");
        for (int i = 0; i < count; i++) {
            int n = from + i;
            ObjectNode member = members.addObject();
            member.put("bioguideId", String.format("C%06d", n));
            member.put("name", "Doe, Sam" + n);
            member.put("partyName", "Democratic");
            member.put("state", n % 5 == 0 ? "Ohio" : "District of Columbia");
            if (n % 5 != 0) {
                member.put("district", 0);
            }
            ObjectNode item = member.putObject("terms").putObject("item");
            item.put("chamber", n % 5 == 0 ? "Senate" : "House of Representatives");
            item.put("startYear", 2025);
        }
        if (hasNext) {
            root.putObject("pagination").put("next", "https://api.congress.gov/v3/member?offset=250");
        }
        try {
            return JSON.writeValueAsBytes(root);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static FetchResponse html(String url, String path) {
        return new FetchResponse(200, resource(path), null, null, url);
    }

    private static String text(String path) {
        return new String(resource(path), StandardCharsets.UTF_8);
    }

    private static byte[] resource(String path) {
        try (var in = OfficeServiceTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException(path);
            }
            return in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(path, e);
        }
    }
}
