# Ingest

The briefing a reader opens is the PUBLIC star: `dim_outlet`, `dim_story`, `dim_date`, and `fact_article`. Paste-a-story still goes through `StoryService.create` and writes only that star.

Schema `ingest` is the corpus. The engine never inserts `PUBLIC.fact_article` or `dim_story`. There is no cluster job, no LLM, and no bias score. `CLUSTERED` stays reserved for a later job.

## Grain

| Table | One row is |
| --- | --- |
| `ingest.dim_publisher` | One version of a publisher. `publisher_code` is the business key. |
| `ingest.dim_publisher_domain` | One registrable domain of a publisher, keyed by `publisher_code`. |
| `ingest.dim_source` | One version of a feed. `source_code` is the business key. |
| `ingest.dim_permission` | One version of a grant. A null `publisher_code` is the default. |
| `ingest.dim_article` | One publisher copy. Unique on `(publisher_code, canonical_url)` when the URL is present. Null URLs do not dedupe. |
| `ingest.fact_article` | The current permitted text of that copy. No story and no bias column. |
| `ingest.bridge_article_source` | One source identity for that copy. Unique `(source_code, dedup_key)` is the retry key. |
| `ingest.fact_article_observation` | One item outcome of one run: `UPDATED`, `UNCHANGED`, or `REJECT`. |
| `ingest.fact_ingestion_run` | One attempt of one source. `run_key` is that attempt. It does not point at a parent run. |
| `ingest.fact_row_audit` | One column change. Actions are `INSERT`, `UPDATE`, `REJECT`, `PURGE`, `SCD_OPEN`, and `SCD_CLOSE`. The hash is stored. The text is not. |
| `ingest.ops_source_lease` | The holder, expiry, and fence for one source. Created when the source is approved. `run_key` stays null until a run is open. |
| `ingest.ops_source_checkpoint` | The cursor and a copy of the fence taken at acquire. |
| `ingest.raw_payload` | Retained bytes. Empty unless a grant sets `expires_at`. |

`record_version` is an audit counter. It is not JPA `@Version`. `lease_generation` is the fence.

SCD2 keeps one current row with a generated column (`NULLS DISTINCT`, so closed rows do not collide). A changed endpoint, grant, approval, or publisher name closes the current row and opens a new one. Facts keep the surrogate they were written with. Retries use `source_code`, so a new SCD row does not open a second bridge.

## Onboarding

Sources live in `news-rater.ingest.sources`. A source stays disabled until `approved` is true. Reconciliation then sets `reviewed_at`, enables the row, and inserts the lease if it is missing. Credentials are the names of environment variables, not the secrets.

`news-rater.flags.ingest` defaults to false, including the canary profile. The scheduler polls only while the flag is on. `--ingest.source=<code>` runs one approved source on the same lease and does not poll.

The retry unit is one fetched document:

- RSS and live Atom store `ETag` and `Last-Modified`. A 304 does no work. Every item in a 200 is applied again.
- An Atom archive stores that archive URL after the document is fully applied.
- A classpath fixture replays to the same facts and bridges.

An item missing from a later document is not a delete. A missing identity, a broken URL, or a `published_at` outside `dim_date` (1900-01-01 through 2100-12-31) is a `REJECT` for that item. The rest of the document still commits, and the cursor advances.
