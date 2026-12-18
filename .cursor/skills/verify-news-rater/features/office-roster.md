# Office roster

Who serves lists the people who hold federal office today, in three branches: Executive, Legislative, and Judicial. The list changes when an official roster changes. A partial roster does not claim a majority and does not draw empty seats.

## Sub-features

- `office-roster`: the sidebar opens Who serves, and the seeded roster is on the page.

## How to get to it (user POV)

- Open the site root. The header brand is "Did you hear the news".
- Who serves is in the sidebar under Resources, below Trending. Opening it lists Judicial, Executive, and Legislative.
- Last updated is at the top, with the time.
- Overview shows Executive, Legislative, and Judicial as equals. The President is not drawn above Congress or the Court.
- Executive lists the President, the Vice President, and the Cabinet.
- Judicial lists the Supreme Court and says other federal courts are not on this roster.
- Legislative says how many senators and representatives are on this roster. The seed is one of each, so it does not say a party controls the chamber and it does not draw vacant seats.
- Senate and House are grouped by state and stay closed. Opening a state shows the people who serve there.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Verification sets `news-rater.flags.office=false` and `news-rater.flags.office-seed=true`, so the page is the checked-in roster and does not call Congress.gov or the White House.

- Action: open Who serves. Command: `scripts/control-news-rater goto /office`. Expect: `expect --text "Who serves"`, `expect --text "Last updated"`, `expect --text "Executive"`, `expect --text "Legislative"`, `expect --text "Judicial"`, `expect --text "Neither chamber reports to the President."`, and `expect --text "Other federal courts are not on this roster."`. Expect absent: `expect-absent --text "Democrats control"`, `expect-absent --text "Republicans control"`, `expect-absent --text "Charles E. Schumer"`, and `expect-absent --text "The roster has not been loaded yet."`.
- Action: capture the overview. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/office-roster.png`.
- Action: open the executive branch. Command: `scripts/control-news-rater click --name "Executive"`. Expect: `expect --text "Donald J. Trump"`, `expect --text "Vice President"`, `expect --text "JD Vance"`, `expect --text "Cabinet"`, and `expect --text "Marco Rubio"`.
- Action: open the judicial branch. Command: `scripts/control-news-rater click --name "Judicial"`. Expect: `expect --text "Supreme Court"`, `expect --text "John G. Roberts, Jr."`, `expect --text "1 chief justice"`, and `expect --text "Other federal courts are not on this roster."`.
- Action: open the legislative branch. Command: `scripts/control-news-rater click --name "Legislative"`. Expect: `expect --text "Senate"`, `expect --text "House"`, `expect --text "New York"`, `expect --text "Louisiana"`, `expect --text "1 senator is on this roster."`, and `expect --text "1 representative is on this roster."`. Expect absent: `expect-absent --text "Caucus is not on this roster."`, `expect-absent --text "Charles E. Schumer"`, `expect-absent --text "Mike Johnson"`, `expect-absent --text "Democrats control"`, `expect-absent --text "Republicans control"`, and `expect-absent --text "seats are not on the current roster"`.
- Action: capture the directory. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/office-legislative.png`.
- Action: narrow the window. Command: `scripts/control-news-rater viewport --width 390 --height 800`.
- Action: open the legislative branch at that width. Command: `scripts/control-news-rater goto /office/legislative`. Expect: `expect --text "1 senator is on this roster."`.
- Action: capture the narrow directory. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/office-roster-narrow.png`.
- Action: restore the window. Command: `scripts/control-news-rater viewport --width 1280 --height 800`.
- Action: open the legislative branch. Command: `scripts/control-news-rater goto /office/legislative`.
- Action: open New York. Command: `scripts/control-news-rater click --name "New York"`. Expect: `expect --text "Charles E. Schumer"`. Expect absent: `expect-absent --text "Mike Johnson"`.
- Action: open Louisiana. Command: `scripts/control-news-rater click --name "Louisiana"`. Expect: `expect --text "Mike Johnson"`.

## Gotchas

- The live poll is off in verification. A missing seed flag leaves the page on "The roster has not been loaded yet." That is not a pass.
- The seed is six people. It must not say a party controls the Senate or the House, and it must not draw a hundred-seat chart.
- Party is text from the roster. The page has no coverage bar.
