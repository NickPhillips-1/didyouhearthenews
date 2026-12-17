# Cluster review

The editorial queue at `/review` lists headlines the clustering job would not assign on its own.

## Sub-features

- `cluster-review`: a fresh database shows "No articles are waiting for review."

## How to get to it (user POV)

- Open `/review`.
- The header brand "Did you hear the news" is on the page.
- When the queue is empty, the status says "No articles are waiting for review."

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. A fresh database has no pending cluster rows.

- Action: open the queue. Command: `scripts/control-news-rater goto /review`. Expect: `scripts/control-news-rater expect --text "No articles are waiting for review"` and `expect --text "Did you hear the news"`.
- Action: capture the empty queue. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/cluster-review-empty.png`. Expect: the file exists after `down`.

A fresh database has no multi-outlet corpus, so a merged story is proved by `ClusterEvaluationTest`, not by this page. The story page spec covers the overview and the headline fallback.

## Gotchas

- The queue is an editorial list. It is not a lean chart.
- Approve, reject, merge, split, reassign, and Review all call `/api/cluster`. There is no login wall. The actor defaults to `local`.
- Review all rejects every article still waiting. Those headlines stay off the story. On an empty queue the button is disabled.
- Verify turns ingest and cluster off, so a fresh verify database does not fill this queue. The operator file turns cluster on.
