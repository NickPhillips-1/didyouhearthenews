package com.newsrater.office;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class OfficeParsersTest {

    @Test
    void congressPageKeepsSeatedMembersAndSkipsABadId() throws Exception {
        CongressPage page = OfficeParsers.parseCongressPage(resource("/office/congress.json"));

        assertThat(page.hasNext()).isFalse();
        assertThat(page.members()).extracting(ParsedHolder::id).containsExactly("S000148", "J000299", "K000000");
        ParsedHolder senator = page.members().get(0);
        assertThat(senator.body()).isEqualTo(OfficeKind.SENATE);
        assertThat(senator.office()).isEqualTo("Senator");
        assertThat(senator.name()).isEqualTo("Charles E. Schumer");
        assertThat(senator.party()).isEqualTo("Democratic");
        assertThat(senator.state()).isEqualTo("New York");
        assertThat(senator.district()).isNull();
        assertThat(senator.since()).isEqualTo("1999");
        ParsedHolder representative = page.members().get(1);
        assertThat(representative.body()).isEqualTo(OfficeKind.HOUSE);
        assertThat(representative.name()).isEqualTo("Mike Johnson");
        assertThat(representative.district()).isEqualTo("4");
        assertThat(representative.imageUrl()).isEqualTo("https://www.congress.gov/img/member/j000299.jpg");
        ParsedHolder commissioner = page.members().get(2);
        assertThat(commissioner.office()).isEqualTo("Resident Commissioner");
        assertThat(commissioner.name()).isEqualTo("Robert F. Kennedy, Jr.");
        assertThat(commissioner.district()).isEqualTo("At large");
    }

    @Test
    void displayNamePutsTheGivenNameFirst() {
        assertThat(OfficeParsers.displayName("Tedford, Mark")).isEqualTo("Mark Tedford");
        assertThat(OfficeParsers.displayName("Kennedy, Robert F., Jr.")).isEqualTo("Robert F. Kennedy, Jr.");
        assertThat(OfficeParsers.displayName("JD Vance")).isEqualTo("JD Vance");
    }

    @Test
    void executiveKeepsThePresidentAndVicePresident() throws Exception {
        List<ParsedHolder> holders = OfficeParsers.parseExecutive(text("/office/executive.html"));

        assertThat(holders).extracting(ParsedHolder::id)
                .containsExactly(OfficeKind.PRESIDENT_ID, OfficeKind.VICE_PRESIDENT_ID);
        assertThat(holders).extracting(ParsedHolder::name).containsExactly("Donald J. Trump", "JD Vance");
        assertThat(holders).extracting(ParsedHolder::party).containsOnlyNulls();
        assertThat(OfficeRosterRules.plausible(OfficeKind.EXECUTIVE, holders)).isTrue();
        assertThat(OfficeRosterRules.plausible(
                OfficeKind.EXECUTIVE, OfficeParsers.parseExecutive(text("/office/executive-no-president.html"))))
                .isFalse();
    }

    @Test
    void portraitsComeFromTheOfficialPage() {
        List<ParsedHolder> executive = OfficeParsers.parseExecutive("""
                <img src="https://www.whitehouse.gov/wp-content/uploads/trump.png?w=400" />
                <h2>President Donald J. Trump</h2>
                <img src="https://cdn.example/not-official.jpg" />
                <img src="https://www.whitehouse.gov/wp-content/uploads/vance.jpg" />
                <h2>Vice President JD Vance</h2>
                """);
        assertThat(executive).extracting(ParsedHolder::imageUrl).containsExactly(
                "https://www.whitehouse.gov/wp-content/uploads/trump.png?w=400",
                "https://www.whitehouse.gov/wp-content/uploads/vance.jpg");

        List<ParsedHolder> cabinet = OfficeParsers.parseCabinet("""
                <h2>Marco Rubio</h2>
                <h3>Secretary of State</h3>
                <img alt="Marco Rubio" src="https://www.whitehouse.gov/wp-content/uploads/marco.jpg?w=400" />
                <h2>About</h2>
                """);
        assertThat(cabinet).extracting(ParsedHolder::imageUrl)
                .containsExactly("https://www.whitehouse.gov/wp-content/uploads/marco.jpg?w=400");
    }

    @Test
    void cabinetUsesOfficeHeadingsAndRequiresTheSecretaryOfState() throws Exception {
        List<ParsedHolder> holders = OfficeParsers.parseCabinet(text("/office/cabinet.html"));

        assertThat(holders).extracting(ParsedHolder::office)
                .containsExactly("Secretary of State", "Secretary of the Treasury");
        assertThat(holders.get(0).id()).isEqualTo(OfficeKind.cabinetId("Secretary of State"));
        assertThat(holders.get(0).name()).isEqualTo("Marco Rubio");
        assertThat(OfficeRosterRules.plausible(OfficeKind.CABINET, holders)).isTrue();
        assertThat(OfficeRosterRules.plausible(
                OfficeKind.CABINET, OfficeParsers.parseCabinet(text("/office/cabinet-no-state.html"))))
                .isFalse();
    }

    @Test
    void courtKeepsNineSittingJustices() throws Exception {
        List<ParsedHolder> holders = OfficeParsers.parseCourt(text("/office/court.html"));

        assertThat(holders).hasSize(9);
        assertThat(holders).extracting(ParsedHolder::name)
                .contains("John G. Roberts, Jr.", "Ketanji Brown Jackson")
                .doesNotContain("Anthony M. Kennedy", "Stephen G. Breyer");
        assertThat(holders.get(0).office()).isEqualTo("Chief Justice");
        assertThat(holders.get(0).id()).isEqualTo(OfficeKind.courtId("John G. Roberts, Jr."));
        assertThat(OfficeRosterRules.plausible(OfficeKind.COURT, holders)).isTrue();
        assertThat(OfficeRosterRules.plausible(
                OfficeKind.COURT, OfficeParsers.parseCourt(text("/office/court-short.html"))))
                .isFalse();
    }

    @Test
    void courtPortraitsComeFromTheBiographyPage() throws Exception {
        List<ParsedHolder> holders = OfficeParsers.parseCourt(text("/office/court-biographies.html"));

        assertThat(holders).extracting(ParsedHolder::name)
                .contains("John G. Roberts, Jr.", "Brett M. Kavanaugh")
                .doesNotContain("Anthony M. Kennedy");
        assertThat(holders.get(0).imageUrl())
                .isEqualTo("https://www.supremecourt.gov/about/justice_pictures/Roberts_8807-16_Crop.jpg");
        assertThat(holders).filteredOn(holder -> "Brett M. Kavanaugh".equals(holder.name()))
                .extracting(ParsedHolder::imageUrl)
                .containsExactly("https://www.supremecourt.gov/about/justice_pictures/Kavanaugh%2012221_005_crop.jpg");
        assertThat(OfficeRosterRules.plausible(OfficeKind.COURT, holders)).isTrue();
    }

    @Test
    void seedIdsMatchTheParserKeys() {
        assertThat(OfficeCatalog.seed()).extracting(ParsedHolder::name).containsExactly(
                "Donald J. Trump",
                "JD Vance",
                "Marco Rubio",
                "John G. Roberts, Jr.",
                "Charles E. Schumer",
                "Mike Johnson");
        assertThat(OfficeCatalog.seed()).extracting(ParsedHolder::id).contains(
                OfficeKind.PRESIDENT_ID,
                OfficeKind.cabinetId("Secretary of State"),
                OfficeKind.courtId("John G. Roberts, Jr."),
                "S000148",
                "J000299");
    }

    private static byte[] resource(String path) throws IOException {
        try (InputStream in = OfficeParsersTest.class.getResourceAsStream(path)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }

    private static String text(String path) throws IOException {
        return new String(resource(path), StandardCharsets.UTF_8);
    }
}
