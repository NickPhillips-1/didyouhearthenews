# Rating system

A reading page explains how outlet labels, the coverage bar, and Gaps work. A fresh database is enough. The page does not load stories.

## Sub-features

- `rating-system`: `/rating-system` shows "How we label coverage", and the copy names Untracked, the starter catalog, and a Gap at 60 percent.
- `rating-system-link`: the footer link "How we label coverage" opens that page from the front page.

## How to get to it (user POV)

- Open `/rating-system`, or follow "How we label coverage" in the footer.
- The header brand "Did you hear the news" stays on the page.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Fresh data has no stories.

- Action: open the methodology page. Command: `scripts/control-news-rater goto /rating-system`. Expect: `expect --text "How we label coverage"`, `expect --text "Untracked means the domain has no side"`, `expect --text "starter catalog"`, and `expect --text "at least 60 percent"`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/rating-system.png`. Expect: the file exists after `down`, and the brand "Did you hear the news" is in the shot.
- Action: open the front page and follow the footer link. Command: `scripts/control-news-rater goto /` then `click --name "How we label coverage"`. Expect: `expect --text "How we label coverage"` and `expect --text "starter catalog"`.

## Gotchas

- The catch-all route sends unknown paths home. `rating-system` is registered before that redirect.
- The footer link is the accessible name "How we label coverage". The heading uses the same words and is not a link.
- The operator's app on port 4200 is a different database. Doctor must show a verification URL and a data directory under `artifacts/verify/instance`.
