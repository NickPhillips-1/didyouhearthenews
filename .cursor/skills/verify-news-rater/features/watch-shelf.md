# Watch shelf

For you shows a Watch band of performances and political programs. A desk hides it. Play opens the video on this page.

## Sub-features

- `watch-band`: a fresh database, with the verification seed on, shows Watch, Tiny Desk, and the political programs on the same page as "No stories yet", after Latest.
- `watch-play`: Play opens a dialog with the video and Open on YouTube. Close video dismisses it.
- `watch-desk`: U.S. hides the band.

## How to get to it (user POV)

- Open the site root. The header brand is "Did you hear the news".
- Watch sits after the topic bands and before More stories when stories exist. With no stories it sits after Latest, not under the header.
- A card's name is "Play" plus the series and the title.
- Close video and Escape leave the dialog. Open on YouTube leaves this site.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Verification sets `news-rater.flags.watch=false` and `news-rater.flags.watch-seed=true`, so the shelf is the checked-in clip for each series and does not call YouTube. The seed titles are stable.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "WATCH"`, `expect --text "Tiny Desk"`, `expect --text "Interpol: Tiny Desk Concert"`, `expect --text "KEXP LIVE"`, `expect --text "COLORS"`, `expect --text "AUDIOTREE LIVE"`, `expect --text "LIKE A VERSION"`, `expect --text "PBS NEWS HOUR"`, `expect --text "PBS News Hour full episode, Dec. 4, 2026"`, `expect --text "MEET THE PRESS"`, `expect --text "Meet the Press Full Episode — December 6"`, `expect --text "FACE THE NATION"`, `expect --text "FRONTLINE"`, `expect --text "Inside the Fight For Yemen (full documentary) | FRONTLINE (PBS)"`, and `expect --text "No stories yet"`. The section label and series names are uppercase on the page, the same way Latest is. The program titles stay in the case they were published.
- Action: capture the shelf. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/watch-shelf.png`.
- Action: play the Meet the Press episode. Command: `scripts/control-news-rater click --name "Play Meet the Press: Meet the Press Full Episode — December 6"`. Expect: `expect --text "Open on YouTube"`.
- Action: capture that dialog. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/watch-politics.png`.
- Action: close the dialog. Command: `scripts/control-news-rater click --name "Close video"`. Expect: `expect-absent --text "Open on YouTube"`.
- Action: play the Tiny Desk concert. Command: `scripts/control-news-rater click --name "Play Tiny Desk: Interpol: Tiny Desk Concert"`. Expect: `expect --text "Open on YouTube"`.
- Action: capture the dialog. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/watch-play.png`.
- Action: close the dialog. Command: `scripts/control-news-rater click --name "Close video"`. Expect: `expect-absent --text "Open on YouTube"`.
- Action: open the U.S. desk. Command: `scripts/control-news-rater goto "/?topic=us"`. Expect: `expect-absent --text "Tiny Desk"`, `expect-absent --text "MEET THE PRESS"`, and `expect --text "No stories yet"`. `click --name "U.S."` hits the Follow U.S. button first and opens signup, so the desk check uses the topic URL the U.S. link points at.
- Action: capture the desk. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/watch-desk.png`.

## Gotchas

- The live poll is off in verification. A missing seed flag leaves the band hidden. That is not a pass.
- "No stories yet" stays. An empty story list is not a failed Watch check, and a Watch band is not a home-list pass by itself.
- Several controls can be named "U.S.". `click` tries buttons before links, and the name match includes Follow U.S., which opens signup for a guest. Open the desk with `goto "/?topic=us"`.
