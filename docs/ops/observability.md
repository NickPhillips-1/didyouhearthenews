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

Search those strings in the process log. A create that never logs `story.create` did not save. An ingest attempt that never logs `ingest.run` did not close. A lag or drift warning that never logs `cluster.lag clear` or `cluster.drift clear` is still open.

## Health

`GET /actuator/health` returns `{"status":"UP"}` when the process is serving. The verification doctor uses this. It does not prove the home page rendered; `scripts/control-news-rater expect` does. Cluster lag and drift do not change this status.

## Flags

`news-rater.flags.image-backfill` skips refetching missing lead images on startup when false.

`news-rater.flags.open-api-ui` turns Swagger and the OpenAPI document on or off (`springdoc.*.enabled` follows it).

`news-rater.flags.ingest` polls approved sources when true. The main file sets it true. The canary profile keeps it false.

`news-rater.flags.cluster` runs clustering after ingest commits, and on the ingest poll as catch-up, when true. The main file sets it true. The canary profile keeps it false. While it is off, `GET /api/cluster/watch` returns empty counts to an administrator.

`news-rater.flags.management-writes` allows production edits from `/management` when true, including the review tab. It stays false until an operator turns it on. Reading the monitor does not require it.

`news-rater.admin.emails` is a comma-separated list of reader emails promoted to administrator at startup and at signup. `/management` requires that session. `/review` opens the Review queue tab. The audit actor is the account email. Cosine is the hashing-v1 value the decider records, and the checked-in fixture is not a live accuracy score. Live precision, recall, and F1 stay "Insufficient evaluation data" until an independent ground-truth set exists.

Clustering is watched at `/management?tab=clustering`. The overview, that tab, and the bias tab say whether the pass is running. Bias distribution is calculated in the same pass, so its line uses that state. It is not on the home page.

`news-rater.cluster.lag-alert` (default `2m`) is how long the oldest headline still waiting may sit before `cluster.lag`. A URL already on a pasted story is not waiting.

`news-rater.cluster.drift-window` (default `24h`) is the window for assignment drift.

`news-rater.cluster.drift-rate` (default `0.15`) is the correction rate, over automatic `ASSIGN` and `CREATE`, that opens `cluster.drift`. The denominator must also reach `news-rater.cluster.drift-min-decisions` (default `20`). Approve and merge stay out of the numerator.

## Canary

A canary is a second process, not a cloud stage:

```bash
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=canary
```

`application-canary.properties` uses `backend/data/newsrater-canary` and turns image backfill, the API document, and ingest off. Do not point it at the operator database `backend/data/newsrater`.

## Not enabled

No production tracer, error tracker, or traffic split. Add those when a deploy target exists.
