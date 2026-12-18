# Cluster watch

Clustering is watched at `/management?tab=clustering`. `/cluster` is gone. The tab requires an administrator.

## Sub-features

- `cluster-watch`: an administrator on a fresh database opens the clustering tab and sees "No clusters yet."

## How to get to it (user POV)

- Open `/management?tab=clustering` while signed out. The login page opens.
- Sign in as the verify administrator.
- The page says "Did you hear the news."
- Verify turns cluster off, so the overview says "Clustering is off." The clustering tab says "No clusters yet."

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. A fresh database has clustering off. The verify profile lists `admin@example.test` as an administrator.

- Action: open the tab signed out. Command: `scripts/control-news-rater goto /management?tab=clustering`. Expect: `scripts/control-news-rater expect --text "Log in"`.
- Action: sign up the administrator. Command: `scripts/control-news-rater goto /signup`, then fill Email `admin@example.test` and Password `NewsRater123!`, then click "Sign up".
- Action: open the tab. Command: `scripts/control-news-rater goto /management?tab=clustering`. Expect: `scripts/control-news-rater expect --text "No clusters yet."` and `expect --text "Did you hear the news"`.
- Action: capture the empty tab. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/cluster-watch-off.png`. Expect: the file exists after `down`.

A fresh database has no clustered headlines. Lag, drift, and a live decision are proved by `ClusterWatchTest`, not by this page.

## Gotchas

- `/cluster` redirects to the home page.
- Verify turns cluster off. The operator file turns cluster on.
- The review tab links to "Watch clustering," which opens this tab. `/review` opens that review tab.
