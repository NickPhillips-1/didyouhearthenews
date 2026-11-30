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

`news-rater.flags.ingest` is true in the main file and false in the canary profile. The scheduler polls only while the flag is on. `--ingest.source=<code>` runs one approved source on the same lease and does not poll. The one-shot listens on `ApplicationReadyEvent` after reconcile and does not read the flag. The 60-second poll fetches approved sources. Latest's 24-hour window is the daily surface. The picture beside a Latest headline is the briefing photo already stored for that URL, when the opened story has one. Share defaults stay off the row. Ingest facts are still headline-only. Each headline in that window becomes one briefing through `StoryService.create`, titled with the headline. A URL already stored on a story is skipped. The ingest flag must be on. A one-shot run does not open stories.

The retry unit is one fetched document:

- RSS and live Atom store `ETag` and `Last-Modified`. A 304 does no work. Every item in a 200 is applied again.
- An Atom archive stores that archive URL after the document is fully applied.
- A classpath fixture replays to the same facts and bridges.
- A news sitemap (`NEWS_SITEMAP`) stores `ETag` and `Last-Modified` the same way RSS does. The item key is the `loc`. `exclude-paths` drops a URL whose path starts with one of those prefixes before validation. That URL is not stored and is not a `REJECT`.

An item missing from a later document is not a delete. A missing identity, a broken URL, a `published_at` outside `dim_date` (1900-01-01 through 2100-12-31), or `HOST_PATH` is a `REJECT` for that item. The rest of the document still commits, and the cursor advances.

## Source notes

`terms-url`, `terms-reviewed-at`, `terms-note`, `retention-limit`, `permitted-fields`, `require-host`, `require-path`, and `exclude-paths` are operator notes. They do not enable a source and they do not purge. Reconciliation does not read them. `terms-reviewed-at` is not `dim_source.reviewed_at`.

`permitted-fields` omitted means do not mask. An empty list writes SQL null for `headline`, `excerpt`, `image_url`, `byline`, and `body`. Those are the tokens. The image token is `image_url`. A list keeps the named columns and nulls the others. Writing SQL null clears that column on the shared fact row.

`retention-limit` is a note. It is not passed to `IngestPurge`.

Unset `grant-expires-at` means `raw_payload` is not kept, and purge does not null fact text. When a current permission's `expires_at` is due, `IngestPurge` nulls `headline`, `excerpt`, `image_url`, `byline`, and `body`, and deletes `ingest.raw_payload`. It does not delete `dim_article` or bridges. A column that another current unexpired bridge still hashes stays.

## Host and path

`domains` assigns the canonical URL. An item whose host is outside that list still inserts, with `canonical_url` null. Domains are not a reject.

`HOST_PATH` fires only when both `require-host` and `require-path` are set. A URL passes only when its registrable domain equals `require-host` and its path starts with `require-path`. `www.nasa.gov` matches `nasa.gov`. A matching host with another path is `HOST_PATH`. When either field is blank, the item is not rejected.

The ten configured sources are approved. Each sets `permitted-fields` to `headline` only, so excerpt, image, byline, and body stay null. `require-host` and `require-path` stay unset. The NASA news-release feed currently links image and science items, not only `/news-release/` paths, so a path rule would store nothing from that feed. Fox News and the New York Times are RSS. CNN is the news sitemap, with `/cnn-underscored/` excluded so commerce URLs are not headlines.

Headline-window samples, reviews, and proposals live in schema `lean`. See [lean.md](lean.md). That CLI does not write `dim_outlet`.
