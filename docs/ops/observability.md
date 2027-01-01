# Observability and exposure

There is no hosted deploy. These are the local controls.

## Logs

`StoryService` writes:

- `story.create` with the URL count and how many outlets were untracked
- `story.fetch.fail` with the URL and the fetch error
- `story.image-backfill skipped` when the backfill flag is off

Ingest writes:

- `ingest.run` with `run_key` and `source_code` when a run closes
- `ingest.fetch.fail` with `run_key` and `source_code` when a fetch or apply fails

Clustering writes, when an alert starts, and a clear line when it ends:

- `cluster.lag oldestMs=... unlabeled=...`
- `cluster.drift rate=... corrections=... decisions=... reviewRate=...`
- `cluster.lag clear`
- `cluster.drift clear`

Monitoring writes on its own schedule, never on the ingest or clustering threads:

- `monitor.job.fail job=MONITORING|EVALUATION_SAMPLE|BENCHMARK code=...` when a measurement task throws
- `monitor.alert metric=... status=... previous=... current=...` when a change opens
- `monitor.alert.cleared metric=...` when that metric is back inside its threshold
- `monitor.backfill from=... points=...` on the first run that rebuilds history from stored timestamps
- `monitor.baseline stories=...` when that first run writes a `BASELINE` coverage row for a published story that had none
- `evaluation.sample day=... pairs=...` when the daily review draws pairs
- `benchmark.scored version=... pairs=...` when a version is scored on the frozen set
- `job.record.fail job=... status=... code=...` when recording the task itself fails

Search those strings in the process log. A create that never logs `story.create` did not save. An ingest attempt that never logs `ingest.run` did not close. A lag or drift warning that never logs `cluster.lag clear` or `cluster.drift clear` is still open. A performance alert that never logs `monitor.alert.cleared` is still open. A monitoring failure is a row in `cluster.fact_job_run`. It does not close a collection run and it does not stop grouping. An alert only flags. It does not retrain, change a threshold, or change how articles are grouped.

## Health

`GET /actuator/health` returns `{"status":"UP"}` when the process is serving. The verification doctor uses this. It does not prove the home page rendered; `scripts/control-news-rater expect` does. Cluster lag, assignment drift, and Algorithm performance alerts do not change this status.

System health (`/management/system-health`) is the operational view: collection, the grouping pass, publishing, the database check, and live updates. Algorithm performance stays on its own page. A step with no stored reading is null, not zero. Availability counts only monitored time. Operational incidents are separate from algorithm alerts. The monitoring job opens and clears them (`monitor.ops.alert`, `monitor.ops.alert.cleared`) and deletes resolved rows after 90 days. Marking an incident identified does not resolve it. A retry uses the collection lease or the grouping lock.

## Flags

`news-rater.flags.image-backfill` skips refetching missing lead images on startup when false.

`news-rater.flags.open-api-ui` turns Swagger and the OpenAPI document on or off (`springdoc.*.enabled` follows it).

`news-rater.flags.ingest` polls approved sources when true. The main file sets it true. The canary profile keeps it false.

`news-rater.flags.cluster` runs clustering after ingest commits, and on the ingest poll as catch-up, when true. The main file sets it true. The canary profile keeps it false. While it is off, `GET /api/cluster/watch` returns empty counts to an administrator.

`news-rater.flags.management-writes` allows production edits from `/management` when true, including the review tab. It stays false until an operator turns it on. Reading the monitor does not require it.

`news-rater.admin.emails` is a comma-separated list of reader emails promoted to administrator at startup and at signup. `/management` requires that session. The audit actor is the account email. Cosine is the hashing-v1 value the decider records. The checked-in fixture is not a live accuracy score.

`news-rater.flags.local-admin-login` is off in the main file. The local profile turns it on and lists `admin@localhost.test`. The login page then shows Log in as admin, which signs in that account without a password. Verify and canary leave the flag off.

Verified accuracy comes only from administrator answers on the daily review: Yes, same event, or No, different events. "I'm not sure" is stored and left out. Targeted pairs (close calls, held articles, possible missed matches) are reported apart and never enter precision or recall. An unreviewed decision is never counted as correct, and a similarity score is never read as accuracy. Precision is null until `news-rater.evaluation.min-reviews` (default 30) representative grouped pairs are answered in the window. Recall and F1 also need 30 answered separated pairs. The new endpoints send null, never a sentence and never NaN. The legacy `/api/management/series` fields still carry the string "Insufficient evaluation data" until the UI stops calling them.

Clustering is watched on Algorithm performance (`/management/algorithm-performance`) and on the Article grouping row of System health (`/management/system-health`). `/management?tab=clustering` redirects to Stories. It is not on the home page. `GET /api/cluster/watch` still returns the lag and assignment-drift snapshot for the log. Bias distribution is calculated when a story is published, and its health row uses that same pass.

`news-rater.cluster.lag-alert` (default `2m`) is how long the oldest headline still waiting may sit before `cluster.lag`. A URL already on a pasted story is not waiting.

`news-rater.cluster.drift-window` (default `24h`) is the window for the log's assignment-drift line.

`news-rater.cluster.drift-rate` (default `0.15`) opens `cluster.drift` when grouping corrections divided by automatic `ASSIGN` and `CREATE` exceed it. The numerator is `cluster.fact_correction` rows with `grouping_correction = TRUE` and no `reversed_at`. The denominator must also reach `news-rater.cluster.drift-min-decisions` (default `20`). Approving or rejecting a held article is a review verdict and stays out of the numerator. Removing an article the grouping step had placed, moving one, combining stories, and separating articles are corrections. This log line is separate from the Algorithm performance alerts.

`news-rater.flags.monitoring` runs the measurement job, the daily review draw, and the benchmark replay when true. The main file sets it true. The canary profile keeps it false. The job waits `news-rater.monitoring.snapshot-delay` (default `PT5M`) between passes, in its own transaction. It compares the last `news-rater.monitoring.current-days` (7) with the `news-rater.monitoring.baseline-days` (28) before them. Needs attention requires the threshold on at least `news-rater.monitoring.sustained-days` (3) of the last `news-rater.monitoring.sustained-window` (4) complete days, so one spike day is only Worth checking. Fewer than `news-rater.monitoring.min-daily-decisions` (50) decisions a day, fewer than `news-rater.monitoring.min-cohort-stories` (30) groups, or fewer than `news-rater.monitoring.min-history-days` (7) days of history is More data needed. The starting thresholds are `news-rater.monitoring.drift.*` and are not a calibrated baseline. Definitions are in [management.md](../management.md).

`news-rater.evaluation.daily-pairs` (default 20, allowed 10 to 20) is how many pairs the daily review draws. `news-rater.evaluation.sample-time` (default `06:00`, server zone) is when. A process that starts with no pairs for today draws at once. `news-rater.evaluation.check-delay` (default `PT15M`) is how often it looks again. `news-rater.evaluation.benchmark-size` (default 200) freezes the fixed set used to compare algorithm versions. Answering a pair and changing the daily count are monitoring data, so they stay available while `news-rater.flags.management-writes` is false.

## Canary

A canary is a second process, not a cloud stage:

```bash
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=canary
```

`application-canary.properties` uses `backend/data/newsrater-canary` and turns image backfill, the API document, ingest, clustering, and monitoring off. Do not point it at the operator database `backend/data/newsrater`.

## Not enabled

No production tracer, error tracker, or traffic split. Add those when a deploy target exists.
