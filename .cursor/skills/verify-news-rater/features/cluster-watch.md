# Cluster watch

Article grouping is watched on Algorithm performance and System health. `/management?tab=clustering` redirects to Stories. `/cluster` is gone. These pages require an administrator.

## Sub-features

- `cluster-watch`: an administrator on a fresh database opens Stories from the old clustering address and sees "No stories yet." System health shows Article grouping as "Waiting for data".

## How to get to it (user POV)

- Open `/management?tab=clustering` while signed out. The login page opens.
- Sign in as the verify administrator.
- The page says "Did you hear the news" and "Read-only mode".
- Stories says "No stories yet."

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. A fresh database has no stories. The verify profile lists `admin@example.test` as an administrator.

- Action: open the old address signed out. Command: `scripts/control-news-rater goto /management?tab=clustering`. Expect: `scripts/control-news-rater expect --text "Log in"`.
- Action: sign up the administrator. Command: `scripts/control-news-rater goto /signup`, then fill Email `admin@example.test` and Password `NewsRater123!`, then click "Sign up".
- Action: open the old address. Command: `scripts/control-news-rater goto /management?tab=clustering`. Expect: `expect --text "No stories yet."` and `expect --text "Stories"` and `expect --text "Did you hear the news"`.
- Action: open System health. Command: `scripts/control-news-rater goto /management/system-health`. Expect: `expect --text "Article grouping"` and `expect --text "Waiting for data"`.
- Action: open Algorithm performance. Command: `scripts/control-news-rater goto /management/algorithm-performance`. Expect: `expect --text "More reviews are needed before we can measure accuracy."`.
- Action: capture Stories. Command: `scripts/control-news-rater goto /management/stories` then `screenshot artifacts/verify/evidence/cluster-watch-off.png`. Expect: the file exists after `down`.

A fresh database has no grouped articles. A live decision is proved by `ClusterWatchTest`, not by this page.

## Gotchas

- `/cluster` redirects to the home page.
- `/management?tab=clustering` opens Stories, not a clustering tab.
- Verify turns clustering off. The operator file turns clustering on.
