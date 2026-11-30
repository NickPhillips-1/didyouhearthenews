# Lean labels

Schema `lean` stores a headline window, human reviews, and proposal rows. It is JDBC only. Hibernate does not map it. The CLI does not start Spring, does not start the ingest scheduler, and does not write `PUBLIC.dim_outlet`.

`not_a_measurement` is true on every proposal. These rows are not a catalog rating and they are not a measured score.

Default JDBC URL, when the working directory is `backend/`:

`jdbc:h2:file:./data/newsrater;AUTO_SERVER=TRUE;IFEXISTS=TRUE`

Pass `--db` to point at another database. Tests use an in-memory URL.

```bash
cd backend && mvn -q exec:java -Dexec.mainClass=com.newsrater.lean.LeanCli -Dexec.args='export --from 2026-11-09 --to 2026-11-29 --out samples.jsonl --blind blind.jsonl'
```

`import-reviews --file reviews.jsonl`

`import-proposals --file proposals.jsonl`

`verify-proposal --domain DOMAIN --from DATE --to DATE --model-version V --pattern TEXT --counterexample ARTICLE_KEY`

A sample is eligible when the inclusive window has at least 8 non-null headlines and at least 2 `published_date_key` values. `largestEventShare` is null. `selectionAssessed` is false. `sampleCode` is the SHA-256 hex of `domain|windowStart|windowEnd`.

## Audit JSONL

One object per domain. Fields: `sampleCode`, `domain`, `publisherCode`, `sourceCodes`, `articleKeys`, `timestamps`, `articles`, `alreadyInSeedCatalog`, `eligible`, `windowStart`, `windowEnd`, `selectionAssessed`, `largestEventShare`. Each `articles` item is `articleKey`, `headline`, `publishedAt`, `publishedDateKey`, and `headlineHash`. `headline` is the snapshot text verbatim.

## Blind JSONL

One object per article of an eligible sample. Fields: `sampleCode`, `articleKey`, `headline`, `publishedAt`. No domain, publisher name, or catalog bias.

## Reviews JSONL

Fields: `sampleCode`, `reviewerId`, `label`, `supportArticleKeys`, `counterexampleArticleKey`.

`label` is `LEFT`, `LEAN_LEFT`, `CENTER`, `LEAN_RIGHT`, `RIGHT`, or `INCONCLUSIVE`. Two agreeing labels write an adjudication. A disagreement with no third review does not. A third review writes the majority, or `INCONCLUSIVE` when the labels split. `INCONCLUSIVE` stays `INCONCLUSIVE`.

## Proposals JSONL

Fields: `domain`, `proposedBias`, `side`, `abstain`, `confidence`, `evidence`, `why`, `wouldChangeMyMind`, `alreadyInSeedCatalog`, `notAMeasurement`, `modelVersion`, `windowStart`, `windowEnd`. `threshold` is optional.

`evidence` items are `{articleKey, headline}`.

An abstain row has `proposedBias` null, `side` null, `abstain` true, `confidence` 0.0, and status `ABSTAINED`. Evidence may be empty. `notAMeasurement` is true. Import stores a supported row as `PENDING` and does not set `APPROVED`. `side` is `LEFT`, `CENTER`, or `RIGHT`, matching `Bias.side()` (`LEAN_LEFT` is `LEFT`, `LEAN_RIGHT` is `RIGHT`). `UNTRACKED` is rejected.

`alreadyInSeedCatalog` is recomputed from `PUBLIC.dim_outlet`. It is true only when that domain is stored with bias `LEFT`, `LEAN_LEFT`, `CENTER`, `LEAN_RIGHT`, or `RIGHT`. The file cannot change the outlet row.

Upsert key: `domain`, `windowStart`, `windowEnd`, `modelVersion`. A retry replaces a `PENDING` or `ABSTAINED` payload and does not open a second row. An `APPROVED` row is left as it is.

`verify-proposal` sets `APPROVED` only when at least two evidence headlines equal the snapshot verbatim, those rows have different `published_date_key` values, `pattern` is not blank, and the counterexample article key is in the snapshot. Otherwise the status stays and the command exits non-zero.
