---
name: run-ingest
description: Start the local ingest engine so the checked-in fixture headlines land in the canary database and cluster into stories. Use when the user asks to run the ingestion engine, pull ingest data, or start the cluster-sample feed.
disable-model-invocation: true
---

# Run the ingest engine

The run that stores rows is the canary fixture sample. It does not fetch a live feed. Live sources in `backend/src/main/resources/application.properties` stay `approved=false`. Do not set `approved=true` on a live source. Do not run `NewsDataReset`. Do not point this run at `backend/data/newsrater`.

`canary` uses `backend/data/newsrater-canary`. `cluster-sample` turns ingest and cluster on and approves seven `FIXTURE` sources. Startup reconciles them, ingests the classpath JSON, and clusters those headlines. Read [docs/cluster.md](../../../docs/cluster.md) and [docs/ingest.md](../../../docs/ingest.md) when the flags or the grant rule are in question.

Do not start the Angular app. The UI stays a separate `ng serve` or a `verify-news-rater` run.

## Before starting

Stop and say what is already up. Do not kill an existing backend.

- Nothing is listening on port 8080.
- No process is already running `spring-boot:run` with `canary,cluster-sample`.

```bash
lsof -nP -iTCP:8080 -sTCP:LISTEN
pgrep -fl 'spring-boot:run'
```

A listener on 8080, or a Maven process whose arguments include `cluster-sample`, means do not start a second copy.

## Start

From `backend/`, in the background:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=canary,cluster-sample
```

## Ready

Ready means both of these are true:

- `GET http://localhost:8080/actuator/health` returns `{"status":"UP"}`.
- The process log contains `ingest.run` with `source_code=` for every fixture code: `cluster-reuters`, `cluster-ap`, `cluster-nyt`, `cluster-fox`, `cluster-npr`, `cluster-politico`, `cluster-nhk`.

`ingest.run` is the close of a run. A process that is `UP` without those seven lines has not finished the pull.

## Report

```bash
curl -sS http://localhost:8080/api/stories
curl -sS http://localhost:8080/api/feed
```

Report the story count from `/api/stories`. That list is the proof the fixtures were ingested and clustered. Report the headline count from `/api/feed`. Latest is a 24-hour window and only includes a publisher whose current source is approved and enabled.

Leave the process running. Tell the user the API is on port 8080 and the database file is `backend/data/newsrater-canary`. Stopping means stopping that Maven process only.
