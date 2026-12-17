package com.newsrater.office;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Reads official roster documents. A short or broken document is returned as-is; the caller keeps the last good rows. */
public final class OfficeParsers {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern SUFFIX = Pattern.compile("^(.*),\\s*(Jr\\.|Sr\\.|II|III|IV|V)$");
    private static final Pattern OFFICE_TITLE = Pattern.compile(
            "^(Secretary|Attorney General|Administrator|Director|United States Trade Representative)\\b.*",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> DELEGATE_STATES = Set.of(
            "District of Columbia",
            "American Samoa",
            "Guam",
            "Northern Mariana Islands",
            "Virgin Islands",
            "U.S. Virgin Islands");

    private OfficeParsers() {
    }

    public static CongressPage parseCongressPage(byte[] json) {
        try {
            JsonNode root = JSON.readTree(json);
            List<ParsedHolder> members = new ArrayList<>();
            JsonNode list = root.path("members");
            if (list.isArray()) {
                for (JsonNode member : list) {
                    ParsedHolder holder = congressMember(member);
                    if (holder != null) {
                        members.add(holder);
                    }
                }
            }
            String next = root.path("pagination").path("next").asText("");
            return new CongressPage(members, !next.isBlank() && !"null".equals(next));
        } catch (IOException e) {
            throw new IllegalArgumentException("congress-json");
        }
    }

    public static List<ParsedHolder> parseExecutive(String html) {
        Document doc = Jsoup.parse(html);
        NamedPortrait president = null;
        NamedPortrait vicePresident = null;
        for (Element heading : doc.select("h2")) {
            String text = clean(heading.text());
            if (text.startsWith("Vice President ")) {
                vicePresident = new NamedPortrait(
                        text.substring("Vice President ".length()).trim(), portraitBefore(heading));
            } else if (text.startsWith("President ")) {
                president = new NamedPortrait(text.substring("President ".length()).trim(), portraitBefore(heading));
            }
        }
        List<ParsedHolder> holders = new ArrayList<>();
        if (president != null && !president.name().isBlank()) {
            holders.add(person(
                    OfficeKind.PRESIDENT_ID,
                    OfficeKind.EXECUTIVE,
                    OfficeKind.PRESIDENT,
                    "President",
                    president.name(),
                    president.imageUrl()));
        }
        if (vicePresident != null && !vicePresident.name().isBlank()) {
            holders.add(person(
                    OfficeKind.VICE_PRESIDENT_ID,
                    OfficeKind.EXECUTIVE,
                    OfficeKind.VICE_PRESIDENT,
                    "Vice President",
                    vicePresident.name(),
                    vicePresident.imageUrl()));
        }
        return holders;
    }

    public static List<ParsedHolder> parseCabinet(String html) {
        Document doc = Jsoup.parse(html);
        List<Element> headings = doc.select("h2, h3");
        List<ParsedHolder> holders = new ArrayList<>();
        for (int i = 0; i < headings.size(); i++) {
            Element heading = headings.get(i);
            if (!"h2".equals(heading.normalName())) {
                continue;
            }
            if (i + 1 >= headings.size() || !"h3".equals(headings.get(i + 1).normalName())) {
                continue;
            }
            String name = clean(heading.text());
            String office = clean(headings.get(i + 1).text());
            if (name.isBlank() || !OFFICE_TITLE.matcher(office).matches()) {
                continue;
            }
            String id = OfficeKind.cabinetId(office);
            if (id.equals("cabinet/")) {
                continue;
            }
            holders.add(person(id, OfficeKind.CABINET, OfficeKind.CABINET, office, name, portraitAfter(heading)));
        }
        return holders;
    }

    public static List<ParsedHolder> parseCourt(String html) {
        Document doc = Jsoup.parse(html, OfficeUrls.COURT);
        if (doc.getElementById("ChiefJustice") != null || doc.getElementById("AssociateJustice") != null) {
            return parseAboutCourt(doc);
        }
        List<ParsedHolder> holders = new ArrayList<>();
        for (Element media : doc.select("div.media")) {
            ParsedHolder holder = justiceFromBiography(media);
            if (holder != null) {
                holders.add(holder);
            }
        }
        return holders;
    }

    /** The short about page names the nine sitting justices and does not publish portraits. */
    private static List<ParsedHolder> parseAboutCourt(Document doc) {
        List<ParsedHolder> holders = new ArrayList<>();
        Element chief = doc.getElementById("ChiefJustice");
        if (chief != null) {
            String name = clean(chief.text());
            if (!name.isBlank()) {
                holders.add(justice(name, "Chief Justice"));
            }
        }
        Element associates = doc.getElementById("AssociateJustice");
        if (associates != null) {
            for (String part : associates.html().split("(?i)<br\\s*/?>")) {
                String name = clean(Jsoup.parse(part).text());
                if (!name.isBlank()) {
                    holders.add(justice(name, "Associate Justice"));
                }
            }
        }
        return holders;
    }

    /** A biography block is one sitting justice. Retired justices are named on the same page and stay off. */
    private static ParsedHolder justiceFromBiography(Element media) {
        Element strong = media.selectFirst("strong");
        if (strong == null) {
            return null;
        }
        String text = clean(strong.text());
        if (text.contains("(Retired)")) {
            return null;
        }
        int chief = text.indexOf("Chief Justice");
        int associate = text.indexOf("Associate Justice");
        String office;
        int officeAt;
        if (chief >= 0 && (associate < 0 || chief <= associate)) {
            office = "Chief Justice";
            officeAt = chief;
        } else if (associate >= 0) {
            office = "Associate Justice";
            officeAt = associate;
        } else {
            return null;
        }
        String name = text.substring(0, officeAt).trim();
        if (name.endsWith(",")) {
            name = name.substring(0, name.length() - 1).trim();
        }
        if (name.isBlank()) {
            return null;
        }
        return person(
                OfficeKind.courtId(name),
                OfficeKind.COURT,
                OfficeKind.SUPREME_COURT,
                office,
                name,
                courtPortrait(media.selectFirst("img")));
    }

    private static String courtPortrait(Element image) {
        if (image == null) {
            return null;
        }
        String src = image.attr("abs:src");
        if (src.isBlank()) {
            src = image.attr("src");
        }
        src = src.replace(" ", "%20");
        if (src.startsWith("justice_pictures/")) {
            src = "https://www.supremecourt.gov/about/" + src;
        }
        if (!src.startsWith("https://") || !src.contains("/justice_pictures/")) {
            return null;
        }
        return src;
    }

    /** Congress.gov lists "Last, First". The page shows "First Last". */
    public static String displayName(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = clean(raw);
        if (trimmed.isEmpty()) {
            return null;
        }
        int comma = trimmed.indexOf(',');
        if (comma < 0) {
            return trimmed;
        }
        String last = trimmed.substring(0, comma).trim();
        String rest = trimmed.substring(comma + 1).trim();
        if (last.isEmpty() || rest.isEmpty()) {
            return trimmed;
        }
        Matcher suffix = SUFFIX.matcher(rest);
        if (suffix.matches()) {
            return suffix.group(1).trim() + " " + last + ", " + suffix.group(2);
        }
        return rest + " " + last;
    }

    private static ParsedHolder congressMember(JsonNode member) {
        String id = text(member, "bioguideId");
        if (id == null || !id.matches("[A-Za-z]\\d{6}")) {
            return null;
        }
        String name = displayName(text(member, "name"));
        if (name == null) {
            return null;
        }
        Term term = latestTerm(member.path("terms").path("item"));
        boolean senate = term == null ? !member.hasNonNull("district") : term.senate();
        String state = blankToNull(text(member, "state"));
        String office = senate ? "Senator" : houseOffice(state);
        String district = senate ? null : districtLabel(member.get("district"));
        String since = term == null || term.startYear() <= 0 ? null : Integer.toString(term.startYear());
        String image = https(member.path("depiction").path("imageUrl").asText(""));
        return new ParsedHolder(
                id,
                OfficeKind.CONGRESS,
                senate ? OfficeKind.SENATE : OfficeKind.HOUSE,
                office,
                name,
                blankToNull(text(member, "partyName")),
                state,
                district,
                since,
                image);
    }

    private static Term latestTerm(JsonNode item) {
        if (item == null || item.isMissingNode() || item.isNull()) {
            return null;
        }
        if (item.isObject()) {
            return term(item);
        }
        Term latest = null;
        if (item.isArray()) {
            for (JsonNode node : item) {
                Term candidate = term(node);
                if (candidate == null) {
                    continue;
                }
                if (latest == null || candidate.startYear() >= latest.startYear()) {
                    latest = candidate;
                }
            }
        }
        return latest;
    }

    private static Term term(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String chamber = node.path("chamber").asText("");
        int start = node.path("startYear").asInt(0);
        if (chamber.isBlank()) {
            return null;
        }
        return new Term(chamber.toLowerCase(Locale.US).contains("senate"), start);
    }

    private static String houseOffice(String state) {
        if ("Puerto Rico".equals(state)) {
            return "Resident Commissioner";
        }
        if (state != null && DELEGATE_STATES.contains(state)) {
            return "Delegate";
        }
        return "Representative";
    }

    private static String districtLabel(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isNumber()) {
            int value = node.intValue();
            return value == 0 ? "At large" : Integer.toString(value);
        }
        String text = node.asText("").trim();
        if (text.isEmpty()) {
            return null;
        }
        return "0".equals(text) ? "At large" : text;
    }

    private static ParsedHolder justice(String name, String office) {
        return person(OfficeKind.courtId(name), OfficeKind.COURT, OfficeKind.SUPREME_COURT, office, name);
    }

    /** The official portrait sits just before the President and Vice President headings. */
    private static String portraitBefore(Element heading) {
        Element current = heading;
        while ((current = previousElement(current)) != null) {
            if ("h2".equals(current.normalName())) {
                return null;
            }
            if ("img".equals(current.normalName())) {
                String url = upload(current);
                if (url != null) {
                    return url;
                }
            }
        }
        return null;
    }

    /** A cabinet portrait follows that person's office heading and precedes the next name. */
    private static String portraitAfter(Element heading) {
        Element current = heading;
        while ((current = nextElement(current)) != null) {
            if ("h2".equals(current.normalName())) {
                return null;
            }
            if ("img".equals(current.normalName())) {
                String url = upload(current);
                if (url != null) {
                    return url;
                }
            }
        }
        return null;
    }

    private static Element previousElement(Element element) {
        Element sibling = element.previousElementSibling();
        if (sibling != null) {
            Element current = sibling;
            while (!current.children().isEmpty()) {
                current = current.child(current.childrenSize() - 1);
            }
            return current;
        }
        return element.parent();
    }

    private static Element nextElement(Element element) {
        if (!element.children().isEmpty()) {
            return element.child(0);
        }
        Element current = element;
        while (current != null) {
            Element sibling = current.nextElementSibling();
            if (sibling != null) {
                return sibling;
            }
            current = current.parent();
        }
        return null;
    }

    private static String upload(Element image) {
        String src = image.attr("abs:src");
        if (src.isBlank()) {
            src = image.attr("src");
        }
        if (!src.startsWith("https://") || !src.contains("/wp-content/uploads/")) {
            return null;
        }
        return src;
    }

    private static ParsedHolder person(String id, String source, String body, String office, String name) {
        return person(id, source, body, office, name, null);
    }

    private static ParsedHolder person(
            String id, String source, String body, String office, String name, String imageUrl) {
        return new ParsedHolder(id, source, body, office, name, null, null, null, null, https(imageUrl));
    }

    private record NamedPortrait(String name, String imageUrl) {
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText("").trim();
        return text.isEmpty() ? null : text;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String https(String url) {
        if (url == null || !url.startsWith("https://")) {
            return null;
        }
        return url;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private record Term(boolean senate, int startYear) {
    }
}
