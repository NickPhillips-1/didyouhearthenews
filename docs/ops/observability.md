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

Search those strings in the process log. A create that never logs `story.create` did not save. An ingest attempt that never logs `ingest.run` did not close.

## Health

`GET /actuator/health` returns `{"status":"UP"}` when the process is serving. The verification doctor uses this. It does not prove the home page rendered; `scripts/control-news-rater expect` does.

## Flags

`news-rater.flags.image-backfill` skips refetching missing lead images on startup when false.

`news-rater.flags.open-api-ui` turns Swagger and the OpenAPI document on or off (`springdoc.*.enabled` follows it).

`news-rater.flags.ingest` polls approved sources when true. The main file sets it true. The canary profile keeps it false.

## Canary

A canary is a second process, not a cloud stage:

```bash
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=canary
```

`application-canary.properties` uses `backend/data/newsrater-canary` and turns image backfill, the API document, and ingest off. Do not point it at the operator database `backend/data/newsrater`.

## Not enabled

No production tracer, error tracker, or traffic split. Add those when a deploy target exists.
