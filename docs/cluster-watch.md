# Real-time clustering, with a page to watch

Ground News publishes the outcome and withholds the matcher. Their [methodology page](https://ground.news/media-bias) says they merge articles about the same event into one story, on the order of tens of thousands of articles a day from about 50,000 sources. Their FAQ says the system finds every article about a recent event and keeps categorizing the reporting. Their founder described the live behavior as picking up a breaking story and continuing to add outlets over the next several hours. A secondary write-up attributes the match itself to natural language processing that can join differently worded headlines, and says a bad join skews every number on the card. They also write cluster summaries, increasingly with a model. None of that is a published algorithm, threshold, or drift metric.

What they publish about change over time is the outlet rating. Bias and factuality are averages of AllSides, Ad Fontes, and Media Bias/Fact Check, and they say those ratings can move as an outlet's coverage changes. That is catalog drift on a left–right scale. Outlet lean in this product stays a demo catalog in the background.

Take the incremental shape. The first headline opens the event. Later coverage joins it, which this job already does with the object rule and the 7-day candidate window in [cluster.md](cluster.md). Watch that join on `/management?tab=clustering`. Their learned matcher, their summary model, and their bias bar stay on their side of the line.

`hashing-v1` is a cached local hash plus the checked-in lexicon. The same headline always gets the same vector. Nothing in the job updates weights. The failure worth measuring is a wrong join: a reviewer rejects, splits, or reassigns an automatic decision. A high review rate is the designed hold path. On the fixture, 6 of 19 headlines go to review.

The reader still sees the briefing. Clustering is watched at `/management?tab=clustering`, beside the Review queue tab. `/review` opens that tab. It stays off the home page.

```mermaid
sequenceDiagram
    participant Ingest as IngestPageWriter
    participant Bus as AfterCommit
    participant Cluster as ClusterPipeline
    participant Watch as ClusterWatchService
    participant Page as ClusterPage
    Ingest->>Bus: headlines stored
    Bus->>Cluster: run unlabeled rows
    Cluster->>Watch: evaluate lag and corrections
    Page->>Watch: GET /api/cluster/watch every 2s
    Watch-->>Page: status plus recent decisions
```

## Run on ingest commit

[ClusterScheduler](../backend/src/main/java/com/newsrater/cluster/ClusterScheduler.java) polls every 60 seconds, on `news-rater.ingest.poll-delay`, the same delay as ingest. Keep that poll as catch-up.

After [IngestPageWriter.apply](../backend/src/main/java/com/newsrater/ingest/IngestPageWriter.java) commits, publish an application event. Ingest does not import `com.newsrater.cluster`. [ClusterPipeline](../backend/src/main/java/com/newsrater/cluster/ClusterPipeline.java) listens after commit and calls the existing `run()` only when `news-rater.flags.cluster` is on. Same engine, same `openClustered` / `syncClustered` path, no page fetch, no model call. Canary stays `cluster=false`, so the listener returns immediately.

`run()` already skips a row that has a membership, so the poll and the commit hook do the same work.

## What to measure

No new schema. `ClusterWatchService` computes both signals. [ClusterController](../backend/src/main/java/com/newsrater/controller/ClusterController.java) calls that service.

**Lag.** The oldest ingest row the pipeline is still supposed to cluster. That is `ClusterStore.unlabeled()`, excluding a row whose URL is already on `PUBLIC.fact_article`. `ClusterPipeline.process` returns without a membership in that case, because manual paste is not reclustered. Those rows stay unlabeled on purpose. They stay out of the unlabeled count, the oldest wait, and the lag alert, so the page does not say "Headlines are waiting" for a skip. Age uses `ingest.fact_article.updated_at`, the time this process stored the row. Alert when that age exceeds `news-rater.cluster.lag-alert` (default 2 minutes) while the flag is on. A blank headline or URL already receives `UNPUBLISHABLE` and is outside this set.

**Assignment drift.** Over `news-rater.cluster.drift-window` (default 24 hours), corrections are `fact_audit` rows with action `REJECT`, `SPLIT`, or `REASSIGN` and an actor other than `cluster`. The denominator is automatic `ASSIGN` plus `CREATE` in that window. Alert when the rate exceeds `news-rater.cluster.drift-rate` (default 0.15) and the denominator is at least `news-rater.cluster.drift-min-decisions` (default 20). One correction must not trip it. Approving a pending row stays out of the numerator. A merge stays out too.

The snapshot includes the review rate from `cluster.fact_run` for context. It does not alert on that rate.

`GET /api/cluster/watch` recomputes the snapshot on every request. `ClusterPipeline.run()` calls the same method so the log still fires when nobody has the page open. Alert state is remembered only to log the transition in and the clear line on the way out:

- `cluster.lag oldestMs=... unlabeled=...`
- `cluster.drift rate=... corrections=... decisions=... reviewRate=...`
- `cluster.lag clear` and `cluster.drift clear`

`/actuator/health` stays up. The doctor uses that endpoint for "the process is serving."

## The page

`GET /api/cluster/watch` returns `ClusterWatchDto`, matched by `ClusterWatch` in [frontend/src/app/models.ts](../frontend/src/app/models.ts) and registered in [scripts/check-dto-contract.mjs](../scripts/check-dto-contract.mjs). `ClusterWatchDecision` is one recent audit row.

`ClusterWatch`: `enabled`, `lagAlert`, `driftAlert`, `unlabeled`, `oldestLagMs`, `corrections`, `decisions`, `correctionRate`, `reviewRate`, `recent`.

`ClusterWatchDecision`: `action`, `headline`, `occurredAt`. The list is the newest 20 of `CREATE`, `ASSIGN`, `REVIEW`, `DEDUPE`, `REJECT`, `SPLIT`, and `REASSIGN`. When the flag is off the list is empty and the counts are zero.

`GET /api/cluster/watch` still returns the lag and drift snapshot for the log. The page that polled it is gone. An administrator watches clustering at `/management?tab=clustering`. Cosine stays the recorded hashing-v1 value, and the fixture is not a live accuracy score.

The overview, the clustering tab, and the bias tab say whether that pass is alive. Bias distribution is calculated when clustering publishes a story, so both lines use the same state.

- Flag off: "Clustering is off." and "Bias distribution is off."
- Flag on, and a pass has landed inside three poll intervals: "Clustering is running." and "Bias distribution is running."
- Flag on, before the first poll: "Clustering is starting." and "Bias distribution is starting."
- Flag on, and the pass has gone quiet: "Clustering is not running." and "Bias distribution is not running."

A quiet pass is `role="alert"`. The other lines are `role="status"`.

The watch snapshot still names lag and drift for the log:

- On, neither alert: "Keeping up."
- Lag: "Headlines are waiting."
- Drift: "Assignments are drifting."
- Both alerts: both sentences.

The calm line is `role="status"`. An alert line is `role="alert"`. Under that, the counts in plain language. Empty list: "No headlines have been clustered yet." A failed fetch says so and keeps the last good snapshot.

The Review queue tab links to "Watch clustering." That link stays off the reader shell.

When this is built, record the route, the log strings, and the three properties in [ops/observability.md](ops/observability.md) and [cluster.md](cluster.md), and add one line in [roadmap.md](roadmap.md) next to Review.

## Proof

- Flag on: after ingest commits, the new article has a membership row without the scheduler. Flag off: apply writes no membership. A row whose URL is already on a pasted story stays unlabeled and does not trip `cluster.lag`. Audit rows above and below the rate log a warning once, then the clear line. [ClusterEvaluationTest](../backend/src/test/java/com/newsrater/cluster/ClusterEvaluationTest.java) stays green. `cd backend && mvn -q test`.
- `node scripts/check-dto-contract.mjs`.
- The page spec lives on `/management?tab=clustering`.
- Feature `management`. Verify turns cluster off, so a fresh database shows "Clustering is off." and "Did you hear the news." Evidence: `artifacts/verify/evidence/management-empty.png`.
