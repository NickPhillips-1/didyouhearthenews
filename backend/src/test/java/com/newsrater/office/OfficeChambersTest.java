package com.newsrater.office;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.OfficeChamberDto;
import com.newsrater.dto.OfficeHolderDto;
import com.newsrater.dto.OfficePartyCountDto;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OfficeChambersTest {

    @Test
    void republicansHaveAMajorityWhenTheyHoldFiftyOneSenateSeats() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "SENATE", "Senator", "Democratic", 45);
        add(people, "SENATE", "Senator", "Independent", 2);
        add(people, "SENATE", "Senator", "Republican", 53);
        OfficeChamberDto senate = senate(people);

        assertThat(senate.complete()).isTrue();
        assertThat(senate.vacant()).isZero();
        assertThat(senate.seatedVoting()).isEqualTo(100);
        assertThat(senate.majorityThreshold()).isEqualTo(51);
        assertThat(senate.majorityParty()).isEqualTo("Republican");
        assertThat(senate.parties()).extracting(OfficePartyCountDto::party)
                .containsExactly("Democratic", "Independent", "Republican");
        assertThat(senate.parties()).extracting(OfficePartyCountDto::count)
                .containsExactly(45, 2, 53);
        assertBalanced(senate);
    }

    @Test
    void anEvenSenateHasNoMajority() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "SENATE", "Senator", "Democratic", 50);
        add(people, "SENATE", "Senator", "Republican", 50);
        OfficeChamberDto senate = senate(people);

        assertThat(senate.complete()).isTrue();
        assertThat(senate.majorityParty()).isNull();
        assertThat(senate.vacant()).isZero();
        assertBalanced(senate);
    }

    @Test
    void aPluralityBelowTheThresholdIsNotAMajority() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "SENATE", "Senator", "Republican", 40);
        add(people, "SENATE", "Senator", "Democratic", 30);
        add(people, "SENATE", "Senator", "Independent", 20);
        OfficeChamberDto senate = senate(people);

        assertThat(senate.complete()).isTrue();
        assertThat(senate.seatedVoting()).isEqualTo(90);
        assertThat(senate.vacant()).isEqualTo(10);
        assertThat(senate.majorityParty()).isNull();
        assertBalanced(senate);
    }

    @Test
    void vacanciesAppearOnlyWhenTheChamberIsComplete() {
        List<OfficeHolderDto> shortRoster = new ArrayList<>();
        add(shortRoster, "SENATE", "Senator", "Democratic", 89);
        OfficeChamberDto incomplete = senate(shortRoster);
        assertThat(incomplete.complete()).isFalse();
        assertThat(incomplete.vacant()).isZero();
        assertThat(incomplete.majorityParty()).isNull();

        List<OfficeHolderDto> fullEnough = new ArrayList<>();
        add(fullEnough, "SENATE", "Senator", "Democratic", 90);
        OfficeChamberDto complete = senate(fullEnough);
        assertThat(complete.complete()).isTrue();
        assertThat(complete.vacant()).isEqualTo(10);
        assertThat(complete.majorityParty()).isEqualTo("Democratic");
        assertBalanced(complete);
    }

    @Test
    void moreSeatedMembersThanSeatsIsNotAChart() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "SENATE", "Senator", "Democratic", 101);
        OfficeChamberDto senate = senate(people);

        assertThat(senate.complete()).isFalse();
        assertThat(senate.vacant()).isZero();
        assertThat(senate.majorityParty()).isNull();
    }

    @Test
    void oneSeatedMemberDoesNotControlTheChamber() {
        List<OfficeHolderDto> people = List.of(
                holder("SENATE", "Senator", "Democratic", "New York"),
                holder("HOUSE", "Representative", "Republican", "Louisiana"));
        List<OfficeChamberDto> chambers = OfficeChambers.summarize(people);

        assertThat(chambers).extracting(OfficeChamberDto::body).containsExactly("SENATE", "HOUSE");
        OfficeChamberDto senate = chambers.get(0);
        OfficeChamberDto house = chambers.get(1);
        assertThat(senate.complete()).isFalse();
        assertThat(senate.vacant()).isZero();
        assertThat(senate.majorityParty()).isNull();
        assertThat(senate.seatedVoting()).isEqualTo(1);
        assertThat(senate.parties()).extracting(OfficePartyCountDto::party).containsExactly("Democratic");
        assertThat(house.complete()).isFalse();
        assertThat(house.vacant()).isZero();
        assertThat(house.majorityParty()).isNull();
        assertThat(house.votingSeats()).isEqualTo(435);
        assertThat(house.majorityThreshold()).isEqualTo(218);
        assertThat(house.parties()).extracting(OfficePartyCountDto::party).containsExactly("Republican");
    }

    @Test
    void delegatesStayOutOfTheHouseArcAndTheMajority() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "HOUSE", "Representative", "Republican", 218);
        add(people, "HOUSE", "Representative", "Democratic", 182);
        add(people, "HOUSE", "Delegate", "Democratic", 5);
        add(people, "HOUSE", "Resident Commissioner", "Independent", 1);
        OfficeChamberDto house = house(people);

        assertThat(house.complete()).isTrue();
        assertThat(house.seatedVoting()).isEqualTo(400);
        assertThat(house.nonVoting()).isEqualTo(6);
        assertThat(house.vacant()).isEqualTo(35);
        assertThat(house.majorityParty()).isEqualTo("Republican");
        assertThat(house.parties()).extracting(OfficePartyCountDto::party)
                .containsExactly("Democratic", "Republican");
        assertThat(house.parties()).extracting(OfficePartyCountDto::count).containsExactly(182, 218);
        assertThat(house.nonVotingParties()).extracting(OfficePartyCountDto::party)
                .containsExactly("Democratic", "Independent");
        assertThat(house.nonVotingParties()).extracting(OfficePartyCountDto::count).containsExactly(5, 1);
        assertBalanced(house);
    }

    @Test
    void aBlankPartyIsNotAssignedAndAJusticeIsNotInEitherChamber() {
        List<OfficeHolderDto> people = new ArrayList<>();
        add(people, "SENATE", "Senator", "Democratic", 50);
        add(people, "SENATE", "Senator", "Republican", 49);
        people.add(holder("SENATE", "Senator", null, "Vermont"));
        people.add(holder("SUPREME_COURT", "Chief Justice", null, null));
        people.add(holder("SUPREME_COURT", "Associate Justice", "Republican", null));
        OfficeChamberDto senate = senate(people);

        assertThat(senate.seatedVoting()).isEqualTo(100);
        assertThat(senate.majorityParty()).isNull();
        assertThat(senate.parties()).extracting(OfficePartyCountDto::party)
                .containsExactly("Democratic", "Not listed", "Republican");
        assertThat(senate.parties()).extracting(OfficePartyCountDto::count).containsExactly(50, 1, 49);
        assertThat(house(people).seatedVoting()).isZero();
        assertBalanced(senate);
    }

    private static void assertBalanced(OfficeChamberDto chamber) {
        int seated = chamber.parties().stream().mapToInt(OfficePartyCountDto::count).sum();
        assertThat(seated).isEqualTo(chamber.seatedVoting());
        if (chamber.complete()) {
            assertThat(seated + chamber.vacant()).isEqualTo(chamber.votingSeats());
        } else {
            assertThat(chamber.vacant()).isZero();
            assertThat(chamber.majorityParty()).isNull();
        }
    }

    private static OfficeChamberDto senate(List<OfficeHolderDto> people) {
        return OfficeChambers.summarize(people).get(0);
    }

    private static OfficeChamberDto house(List<OfficeHolderDto> people) {
        return OfficeChambers.summarize(people).get(1);
    }

    private static void add(List<OfficeHolderDto> people, String body, String office, String party, int count) {
        for (int i = 0; i < count; i++) {
            people.add(holder(body, office, party, "Ohio"));
        }
    }

    private static int nextId;

    private static OfficeHolderDto holder(String body, String office, String party, String state) {
        nextId += 1;
        return new OfficeHolderDto("holder-" + nextId, body, office, "Member", party, state, null, null, null);
    }
}
