# My News Bias

The landing page shows My News Bias for a signed-in reader. The card names the reader, counts opened stories, and links to what you're reading. Guests do not see it.

## Sub-features

- `my-news-bias-guest`: a guest front page does not show My News Bias.
- `my-news-bias-empty`: a signed-in reader with no opened stories sees the card, 0 Stories, 0 Articles, a `?` bar, and See what you're reading.
- `my-news-bias-open`: after a signed-in reader opens a story, the card counts that story and the reading list names it.

## How to get to it (user POV)

- Open the site root.
- My News Bias is on the landing page for a signed-in reader only.
- See what you're reading opens the list of stories the reader opened.

## Driving it with scripts/control-news-rater

The harness is not an automated markdown runner. Feature id `my-news-bias`.

Preconditions: `up` and `doctor ok`. Fresh data has no stories.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "Did you hear the news"` and `expect-absent --text "My News Bias"`.
- Action: read the accessible tree. Command: `scripts/control-news-rater aria`. Expect: no heading "My News Bias".
- Action: capture the guest front page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/my-news-bias-guest.png`.

`my-news-bias-empty`, `my-news-bias-open`, and the reading list need a signed-in reader. Log in through [account-onboarding.md](account-onboarding.md) or return login, then drive:

- Action: open the front page. Expect: `expect --text "My News Bias"`, `expect --text "0 Stories"`, and `expect --text "See what you're reading"`.
- Action: capture the empty card. Command: `screenshot artifacts/verify/evidence/my-news-bias-empty.png`.
- Action: open `/reading`. Expect: `expect --text "Open a story from the front page"`. Capture `artifacts/verify/evidence/my-news-bias-reading.png`.

`my-news-bias-open` is unmet on a fresh verify database until a story exists. When stories exist, open the lead while signed in, return to `/`, and expect the card to count that story.

## Gotchas

- Empty home still says "No stories yet". Guests still do not see My News Bias.
- The operator's app on port 4200 is a different database. Doctor must show a verification URL and a data directory under `artifacts/verify/instance`.
- A signed-in card uses the email name before the at-sign.
