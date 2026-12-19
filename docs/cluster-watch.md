# Real-time clustering, with a page to watch

Ground News publishes the outcome and withholds the matcher. Their [methodology page](https://ground.news/media-bias) says they merge articles about the same event into one story, on the order of tens of thousands of articles a day from about 50,000 sources. Their FAQ says the system finds every article about a recent event and keeps categorizing the reporting. Their founder described the live behavior as picking up a breaking story and continuing to add outlets over the next several hours. A secondary write-up attributes the match itself to natural language processing that can join differently worded headlines, and says a bad join skews every number on the card. They also write cluster summaries, increasingly with a model. None of that is a published algorithm, threshold, or drift metric.

What they publish about change over time is the outlet rating. Bias and factuality are averages of AllSides, Ad Fontes, and Media Bias/Fact Check, and they say those ratings can move as an outlet's coverage changes. That is catalog drift on a left–right scale. Outlet lean in this product stays a demo catalog in the background.

Take the incremental shape. The first headline opens the event. Later coverage joins it, which this job already does with the object rule and the 7-day candidate window in [cluster.md](cluster.md). Watch that join on Algorithm performance and System health. Their learned matcher, their summary model, and their bias bar stay on their side of the line.

`hashing-v1` is a cached local hash plus the checked-in lexicon. The same headline always gets the same vector. Nothing in the job updates weights. The failure worth measuring is a wrong join: a reviewer rejects, splits, or reassigns an automatic decision. A high review rate is the designed hold path. On the fixture, 6 of 19 headlines go to review.

The reader still sees the briefing. Clustering is watched on Algorithm performance (`/management/algorithm-performance`) and on the Article grouping row of System health. `/management?tab=clustering` redirects to Stories. It stays off the home page.

```mermaid
sequenceDiagram
    participant Ingest as IngestPageWriter
    participant Bus as AfterCommit
    participant Cluster as ClusterPipeline
    participant Watch as ClusterWatchService
    participant Monitor as MonitoringJob
    Ingest->>Bus: headlines stored
    Bus->>Cluster: run unlabeled rows
    Cluster->>Watch: evaluate lag and corrections
    Note over Watch: logs cluster.lag and cluster.drift
    Monitor->>Monitor: own schedule and transaction
    Note over Monitor: flags only; never regroups
```

## Run on ingest commit

[ClusterScheduler](../backend/src/main/java/com/newsrater/cluster/ClusterScheduler.java) polls every 60 seconds, on `news-rater.ingest.poll-delay`, the same delay as ingest. Keep that poll as catch-up.

After [IngestPageWriter.apply](../backend/src/main/java/com/newsrater/ingest/IngestPageWriter.java) commits, publish an application event. Ingest does not import `com.newsrater.cluster`. [ClusterPipeline](../backend/src/main/java/com/newsrater/cluster/ClusterPipeline.java) listens after commit and calls the existing `run()` only when `news-rater.flags.cluster` is on. Same engine, same `openClustered` / `syncClustered` path, no page fetch, no model call. Canary stays `cluster=false`, so the listener returns immediately.

`run()` already skips a row that has a membership, so the poll and the commit hook do the same work.

## What to measure

No new schema. `ClusterWatchService` computes both signals. [ClusterController](../backend/src/main/java/com/newsrater/controller/ClusterController.java) calls that service.

**Lag.** The oldest ingest row the pipeline is still supposed to cluster. That is `ClusterStore.unlabeled()`, excluding a row whose URL is already on `PUBLIC.fact_article`. `ClusterPipeline.process` returns without a membership in that case, because manual paste is not reclustered. Those rows stay unlabeled on purpose. They stay out of the unlabeled count, the oldest wait, and the lag alert, so the page does not say "Headlines are waiting" for a skip. Age uses `ingest.fact_article.updated_at`, the time this process stored the row. Alert when that age exceeds `news-rater.cluster.lag-alert` (default 2 minutes) while the flag is on. A blank headline or URL already receives `UNPUBLISHABLE` and is outside this set.

**Assignment drift.** Over `news-rater.cluster.drift-window` (default 24 hours), corrections are `cluster.fact_correction` rows with `grouping_correction = TRUE` and no `reversed_at` (`ClusterStore.correctionsSince`). The denominator is automatic `ASSIGN` plus `CREATE` in that window. Alert when the rate exceeds `news-rater.cluster.drift-rate` (default 0.15) and the denominator is at least `news-rater.cluster.drift-min-decisions` (default 20). One correction must not trip it.

Answering a held article is a review verdict, not a correction, so approving or rejecting a pending row stays out of the numerator. Removing an article the grouping step had placed, moving one, combining stories, and separating articles are corrections. Counting every `REJECT` was the bug behind the administrator's 751% rate: 2,576 rejections of held articles over 343 automatic decisions. `StoriesCorrectedTest.rejectingHeldArticlesInBulkLeavesTheRateAtZeroAndNeverAboveOne` holds the new numerator, and the rate can no longer exceed 1 because `cluster.fact_correction` records one verdict per answered article.

The snapshot includes the review rate from `cluster.fact_run` for context. It does not alert on that rate.

`GET /api/cluster/watch` recomputes the snapshot on every request. `ClusterPipeline.run()` calls the same method so the log still fires when nobody has the page open. Alert state is remembered only to log the transition in and the clear line on the way out:

- `cluster.lag oldestMs=... unlabeled=...`
- `cluster.drift rate=... corrections=... decisions=... reviewRate=...`
- `cluster.lag clear` and `cluster.drift clear`

`/actuator/health` stays up. The doctor uses that endpoint for "the process is serving."

## The log snapshot

`GET /api/cluster/watch` returns `ClusterWatchDto`, matched by `ClusterWatch` in [frontend/src/app/models.ts](../frontend/src/app/models.ts) and registered in [scripts/check-dto-contract.mjs](../scripts/check-dto-contract.mjs). `ClusterWatchDecision` is one recent audit row. The page that polled this every two seconds is gone. The endpoint stays so the log still has a snapshot, and so tests can read the correction rate.

`ClusterWatch`: `enabled`, `lagAlert`, `driftAlert`, `unlabeled`, `oldestLagMs`, `corrections`, `decisions`, `correctionRate`, `reviewRate`, `recent`.

`ClusterWatchDecision`: `action`, `headline`, `occurredAt`. The list is the newest 20 of `CREATE`, `ASSIGN`, `REVIEW`, `DEDUPE`, `REJECT`, `SPLIT`, and `REASSIGN`. When the flag is off the list is empty and the counts are zero. Cosine stays the recorded hashing-v1 value, and the fixture is not a live accuracy score.

The snapshot still names lag and drift for the log:

- On, neither alert: keeping up.
- Lag: headlines are waiting.
- Drift: assignments are drifting.
- Both alerts: both.

## Where an administrator watches it now

The redesigned Management section reads the same rows through `/api/management`. Every endpoint needs an administrator session (`AdminGate.requireAdmin`); the paths that change what readers see also need `news-rater.flags.management-writes` (`AdminGate.requireWriter`). Definitions are in [management.md](management.md).

| Method | Path | Serves |
| --- | --- | --- |
| GET | `/api/management/dashboard` | Overview: what is on the website, what needs attention, the whole-site coverage bar, the grouping summary, the newest ten activity items |
| GET | `/api/management/dashboard/chart` | Overview line chart for a site metric (`published_stories`, `published_articles`, `articles_collected`, `active_news_sources`, `political_coverage`) and range (`24h`, `7d`, `30d`, `90d`, `365d`, `all`) |
| GET | `/api/management/counts` | The sidebar badge and the live header |
| GET | `/api/management/stories` | The Stories list, filtered, sorted, and paged on the server, with a true total |
| GET | `/api/management/stories/{ref}` | One story: the public story, coverage, articles in every state, evidence, suggestions, history, allowed actions |
| POST | `/api/management/changes/preview` | What readers would see before and after; `allowed=false` with `blockedReason` instead of an error |
| POST | `/api/management/changes` | Applies the change (writer) |
| POST | `/api/management/changes/{id}/undo` | Reverses it (writer); combine and separate answer `NOT_REVERSIBLE` |
| GET | `/api/management/review-items` | Needs review. Optional `category`, `priority` (`HIGH`, `MEDIUM`, `LOW`), `status` (`new`, `answered`), `q`, `from`, `to`. Ordered by impact, then flagged time. Cursor paged |
| POST | `/api/management/review-items/{id}/answer` | One answer; an answer that changes the site in read-only mode returns `BLOCKED_READ_ONLY`. A later answer is a new row |
| GET | `/api/management/review-history` | Completed reviews, newest first. Optional `scope=today`, `corrections=true`, `category`, `q`, `from`, `to` |
| GET | `/api/management/coverage` | Political coverage for every published story, equal to the public bar |
| GET | `/api/management/news-sources`, `/news-sources/{code}` | Publications with their feeds nested, with possible duplicates flagged. The list includes political composition of registered and approved sources |
| GET | `/api/management/news-sources/history` | Collection history for `articles_collected`, `articles_published`, `success_rate`, `failed_attempts`, or `active_sources`, over `1D`, `1W`, `1M`, `3M`, `1Y`, or `ALL`. `NO_HISTORY` when nothing was recorded |
| POST | `/api/management/news-sources/preview`, `/news-sources/{code}/test` | Checks a feed without storing articles or approving the source |
| POST | `/api/management/news-sources` | Adds an unapproved source (writer) |
| POST | `/api/management/news-sources/{code}/approve` | Approves the publication's current feeds (writer) |
| POST | `/api/management/news-sources/{code}/reject`, `/pause`, `/resume` | Stops, pauses, or resumes collection without deleting articles (writer) |
| PUT | `/api/management/news-sources/{code}`, `/news-sources/{code}/rating` | Edits the source or records a publication rating (writer) |
| GET | `/api/management/recent-activity` | The merged activity feed, cursor paged. Related records that share a stored correlation id or ingest run are grouped. `focus`, `from`, `to`, `severity`, `service`, `source`, `algorithm`, and `technical` filter the page |
| GET | `/api/management/recent-activity/summary` | Underlying counts since `from` (events, stories, articles, corrections, errors) |
| GET | `/api/management/recent-activity/volume` | Recorded event counts for `metric` and `range` |
| GET | `/api/management/recent-activity/{id}` | One event, its stored related records, and any trace steps that have rows |
| GET | `/api/management/health` | Eight processes with their statuses |
| GET | `/api/management/events` | The live stream: `ready` on connect, named `change` events, a heartbeat every `news-rater.management.heartbeat` (default 15s) |
| GET | `/api/management/performance` | Algorithm performance: incoming articles, grouping behavior, and verified accuracy, for 24h, 7d, 30d, 90d, or a custom range of at most 90 days |
| GET | `/api/management/performance/metrics/{code}/points` | The stories behind one chart point |
| GET | `/api/management/performance/versions` | Algorithm versions, newest first |
| GET | `/api/management/performance/versions/compare` | Two versions scored on the same frozen benchmark pairs |
| GET | `/api/management/evaluation/today` | Today's review pairs. Reading never draws a pair |
| POST | `/api/management/evaluation/pairs/{id}/label` | Same event, different events, unsure, or skip. A second answer supersedes the first and both stay. Skip is excluded from accuracy |
| GET, PUT | `/api/management/evaluation/settings` | Pairs per day, between 10 and 20 |

Clustering shows up as the Article grouping and Article processing rows of `/api/management/health`, and as the measurements on Algorithm performance. The legacy `/api/management` paths (`/overview`, `/clusters`, `/bias`, `/sources`, `/queue`, `/activity`, `/series`, `/preview`, `/actions`) still answer until the UI stops calling them. `/series` still returns the string "Insufficient evaluation data" for its nine accuracy fields. `/performance` sends null instead.

## Changes in performance

`MonitoringJob` runs every `news-rater.monitoring.snapshot-delay` (default 5 minutes) when `news-rater.flags.monitoring` is true. The canary profile keeps that flag false. Each pass is its own transaction. A thrown error is logged as `monitor.job.fail` and stored in `cluster.fact_job_run`. The job is never called from ingest or clustering, so a measurement failure cannot fail a collection run or a grouping pass.

A pass writes `cluster.fact_monitor_point` for the current and previous hour and for today and yesterday, then compares the last `news-rater.monitoring.current-days` (7) with the `news-rater.monitoring.baseline-days` (28) before them. The first pass rebuilds count metrics from rows that already carry a timestamp (`fact_audit`, `dim_article.inserted_at`, `fact_ingestion_run`, `fact_run`) and marks those points `backfilled = TRUE`. It also writes one `cluster.fact_distribution` row with `reason_code = 'BASELINE'` for every published grouped story that has none. That row is computed now and labeled as computed now.

`DriftDetector` gives each watched metric one status:

- **Working normally.** The current window is inside its threshold.
- **Worth checking.** The window crosses the threshold, but fewer than 3 of the last 4 complete days do.
- **Needs attention.** The window crosses the threshold and at least 3 of the last 4 complete days do. One breaking-news day cannot open this.
- **More data needed.** The history is shorter than 7 days, the window or the baseline is below the minimum sample, or an accuracy metric has fewer than 30 reviews in a stratum.

The watched metrics and their starting thresholds (`news-rater.monitoring.drift.*`, not yet calibrated on production history):

| Metric | Needs a look when |
| --- | --- |
| `single_article_share` | rises by at least 10 percentage points |
| `average_story_size` | falls by at least 25% |
| `precision` | verified precision falls by at least 3 percentage points |
| `recall` | verified recall falls by at least 5 percentage points |
| `stories_corrected` | at least doubles, and at least 20 stories were reviewed |
| `processing_failures` | exceeds 1% |

Ratios are pooled: the sum of numerators over the sum of denominators, so a busy day weighs more than a quiet one. Volume, as a contributing factor, is compared per day with the baseline window. An open alert records the metric, its category (incoming articles, grouping behavior, confirmed accuracy, or collection and infrastructure), when it started, the previous and current values with their samples, the affected articles, contributing factors, a version change when one falls in the window, and up to five example stories. Opening or clearing an alert publishes `PERFORMANCE_ALERT` or `PERFORMANCE_ALERT_CLEARED` on the live stream.

A grouping change is a grouping alert. An accuracy change is an accuracy alert. One is never reported as the other. Nothing in this path retrains, edits a threshold, writes a membership, or changes what readers see.

## Verified accuracy

Accuracy comes only from human labels. The sampler draws `news-rater.evaluation.daily-pairs` pairs a day (default 20, allowed 10 to 20) from the last 7 days of decisions. About two thirds are representative: a random pair from the same story (`RANDOM_GROUPED`) or a random pair the engine scored and left apart (`RANDOM_SEPARATED`). The rest are targeted (`BORDERLINE`, `LOW_CONFIDENCE`, `POSSIBLE_MISSED_MATCH`) and are reported apart so hard examples never move the headline numbers. A labeled pair is not drawn again. An article with no stored features is skipped. The prediction stays hidden until the pair is answered.

Only representative pairs answered same or different count. "I'm not sure" is stored and excluded. An unreviewed decision is never counted as correct. For each stratum and day, answers are weighted by the population they were drawn from: T = Σ N · same / answered.

- Correctly grouped articles (precision) = T_grouped / Σ N_grouped. Null until 30 grouped answers in the window.
- Articles found together (recall) = T_grouped / (T_grouped + T_separated). Null until 30 grouped answers and 30 separated answers.
- F1 = 2PR / (P + R), null when either input is null.
- Incorrect merges are grouped pairs answered different. Incorrect splits are separated pairs answered same.
- Stories I corrected is distinct stories with a grouping correction divided by distinct stories with a review verdict. The rate is null when no story was reviewed.

A 95% Wilson interval is sent beside a value that has a sample. A zero denominator is null. The JSON never contains NaN or Infinity, and these endpoints never send a sentence in place of a number. The fixed benchmark is the first 200 answered representative pairs, then frozen. Each algorithm version is scored on that set by replaying the later article against a one-article story built from the earlier article's stored features. That replay writes a benchmark result only. It does not change grouping. Benchmark scores compare versions with each other and are not live accuracy. Pairs the engine never scored as candidates are assumed to be different events. That is a stated limit, not a measurement.

The formulas, the metric codes, and the words the page uses are in [management.md](management.md). The log strings and the properties are in [ops/observability.md](ops/observability.md).

## Proof

- Flag on: after ingest commits, the new article has a membership row without the scheduler. Flag off: apply writes no membership. A row whose URL is already on a pasted story stays unlabeled and does not trip `cluster.lag`. Audit rows above and below the rate log a warning once, then the clear line. [ClusterEvaluationTest](../backend/src/test/java/com/newsrater/cluster/ClusterEvaluationTest.java) stays green.
- A failing measurement does not fail a collection run or a grouping pass (`ManagementMonitoringIsolationTest`). Drift statuses, the sustained-day rule, and the section 10 thresholds are `DriftDetectorStatusTest`. Precision, recall, F1, the 30-answer minimum, and the exclusion of "I'm not sure" are `EvaluationEstimatorTest`. The performance and evaluation endpoints are `ManagementPerformanceEndpointsTest`.
- `node scripts/check-dto-contract.mjs`.
- The administrator page is `/management/algorithm-performance`. `/management?tab=clustering` redirects to Stories. The verify feature file that still expects the retired clustering tab is the frontend worker's to rewrite.
