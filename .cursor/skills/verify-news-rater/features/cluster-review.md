# Cluster review

Needs review is the list of articles and stories that may need a correction. It is `/management/needs-review`. `/review` opens that page. It requires an administrator.

## Sub-features

- `cluster-review`: an administrator on a fresh database sees "No articles are waiting for review."

## How to get to it (user POV)

- Open `/review` while signed out. The login page opens.
- Sign in as the verify administrator.
- The page says "Did you hear the news" and "Read-only mode".
- When nothing is waiting, the page says "No articles are waiting for review."

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. A fresh database has nothing waiting. The verify profile lists `admin@example.test` as an administrator and leaves management writes off.

- Action: open the page signed out. Command: `scripts/control-news-rater goto /review`. Expect: `scripts/control-news-rater expect --text "Log in"`.
- Action: sign up the administrator if this journey did not already. Command: `scripts/control-news-rater goto /signup`, then fill Email `admin@example.test` and Password `NewsRater123!`, then click "Sign up".
- Action: open Needs review. Command: `scripts/control-news-rater goto /review`. Expect: `expect --text "No articles are waiting for review."` and `expect --text "Needs review"` and `expect --text "Did you hear the news"` and `expect --text "Read-only mode"`.
- Action: capture the empty page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/cluster-review-empty.png`. Expect: the file exists after `down`.

Today's accuracy pairs are a separate tab, `/management/needs-review?category=daily`. On a fresh database that tab says "There aren't enough grouped articles to review yet."

## Gotchas

- Needs review is an editorial list. It is not a political-coverage chart.
- Read-only mode blocks answers that change the website. "I'm not sure" can still be saved.
- Verify turns ingest and clustering off, so a fresh database does not fill this list.
