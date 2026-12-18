# Cluster review

The editorial queue lists headlines the clustering job would not assign on its own. It is the Review queue tab on `/management`. `/review` opens that tab. It requires an administrator.

## Sub-features

- `cluster-review`: an administrator on a fresh database sees "No articles are waiting for review."

## How to get to it (user POV)

- Open `/review` while signed out. The login page opens, then a signed-in administrator lands on the management Review queue tab.
- Sign in as the verify administrator.
- The page says "Did you hear the news".
- When the queue is empty, the status says "No articles are waiting for review."
- Production changes are off, so the page says so.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. A fresh database has no pending cluster rows. The verify profile lists `admin@example.test` as an administrator.

- Action: open the queue signed out. Command: `scripts/control-news-rater goto /review`. Expect: `scripts/control-news-rater expect --text "Log in"`.
- Action: sign up the administrator if this journey did not already. Command: `scripts/control-news-rater goto /signup`, then fill Email `admin@example.test` and Password `NewsRater123!`, then click "Sign up".
- Action: open the queue. Command: `scripts/control-news-rater goto /review`. Expect: `scripts/control-news-rater expect --text "No articles are waiting for review"` and `expect --text "Did you hear the news"` and `expect --text "Production changes are off."`.
- Action: capture the empty queue. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/cluster-review-empty.png`. Expect: the file exists after `down`.

A fresh database has no multi-outlet corpus, so a merged story is proved by `ClusterEvaluationTest`, not by this page. The story page spec covers the overview and the headline fallback.

## Gotchas

- The queue is an editorial list. It is not a lean chart.
- Approve, reject, merge, split, reassign, and Review all call `/api/cluster`. The actor is the administrator email. `news-rater.flags.management-writes` stays false in verify, so those actions return "Production changes are off."
- Review all rejects every article still waiting when writes are on. Those headlines stay off the story. On an empty queue the button is disabled.
- Verify turns ingest and cluster off, so a fresh verify database does not fill this queue. The operator file turns cluster on.
