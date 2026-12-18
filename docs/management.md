# Management

Management is the administrator's view of the platform at `/management`. It reads the same rows the public site reads and the corpus behind them. It never runs clustering, fetches a page, or calls a model when a page opens. Every number on it is defined here. If the code and this file disagree, change one of them in the same commit. A definition that names V12 or a later migration describes the state after that migration lands; until then the value is reported as not available.

An administrator is a `reader_account` with `admin` set (`news-rater.admin.emails`). `AdminGate.requireAdmin()` guards every read on `/api/management/**`. `AdminGate.requireWriter()` also needs `news-rater.flags.management-writes`. While that flag is false the UI says "Read-only mode": nothing that changes what readers see can be applied. Evaluation answers and the daily sample size are monitoring data, not changes to the website, so they stay available in read-only mode.

## Where the numbers come from

| Schema | Holds | Written by |
| --- | --- | --- |
| `ingest` | Collected articles, feeds, publishers, collection runs | `IngestPipeline`, `IngestPageWriter`, `SourceReconciler` |
| `cluster` | Grouping features, groups (`dim_event`), membership, decisions, traces, coverage history, corrections, monitoring | `ClusterPipeline`, `ClusterReviewService`, `ClusterPublisher`, Management |
| `PUBLIC` | What readers open: `dim_story`, `fact_article`, `dim_outlet` | `StoryService.create`, `StoryService.syncClustered` |
| `lean` | Lean proposals, never a measurement | `LeanCli` |

Times are UTC on the wire (ISO-8601). Windows are half-open: `from <= t < to`.

## Articles

- **Collected.** A row in `ingest.dim_article`. Collected at is `dim_article.inserted_at`. Collection keeps the headline, link, photo, and publish time (`permitted-fields` are `headline` and `image_url`). The article text is never stored, so "Articles collected" means "articles we know about", not "articles we have the text of".
- **Grouped.** `cluster.fact_membership.state = 'APPROVED'` and `event_key IS NOT NULL`. The grouping step accepted it automatically (`actor = 'cluster'`) or an administrator approved it. "Approved" is the same state; the UI says "grouped" for articles and keeps "approved" for news sources and the Approve answer.
- **Waiting for review.** `state = 'PENDING'`. The grouping step found a possible story and would not decide alone. The candidate is `event_key`; the reason is `veto`.
- **Left out.** `state IN ('REJECTED', 'UNPUBLISHABLE')`. Rejected by an administrator, or no headline or link.
- **Not processed yet.** No membership row, a non-blank headline and link, and the link is not on `PUBLIC.fact_article` (the `ClusterWatchService.waiting()` rule). A link already on a pasted story is never grouped and is not counted here.
- **Published.** A `PUBLIC.fact_article` row on a published story. For a clustered story that requires: grouped, a non-blank headline and link, a news source with a current feed that is approved and enabled (`ClusterStore.granted`), and not a duplicate copy.
- **Duplicate copy.** `duplicate_of IS NOT NULL`: the same normalized headline is already in the group. It stays in the group, off the public story, and is named in the story overview.

## Stories

- **Story.** One event a reader opens. A clustered story is one `cluster.dim_event` plus at most one `PUBLIC.dim_story` (`dim_event.story_key`). A manual story is a `PUBLIC.dim_story` with origin `MANUAL` written by `StoryService.create`: pasted links, and the home page when a reader opens a Latest headline that has no story (`HomeComponent.openLatest`). That includes a headline whose membership was rejected. Manual stories are never regrouped.
- **Story ref.** `s<story_key>` for a story in `PUBLIC.dim_story`, `e<event_key>` for a group that has no public story. The Story ID shown to the administrator is `story_key`; `event_key` appears only in technical details.
- **Published.** A `dim_story` row with origin `MANUAL` or at least one `fact_article`, and `hidden_at IS NULL`. This is exactly the `StoryService.list` and `get` filter, so the count equals what readers can open.
- **Hidden.** `dim_story.hidden_at IS NOT NULL` (V12). `StoryService.get` returns 404, and list, search, and the Latest link skip it. Clustering keeps the flag when it syncs the story.
- **Not published.** A `dim_event` with `story_key IS NULL`: no grouped article from an approved feed yet.
- **On the front page.** Published, and placed on the home page for a signed-out reader on For you with no search, by the same selection function the home page uses (`frontPageStoryIds`). The browser computes it from `StoryApiService.list()`; the backend only filters by those ids.
- **Visible to readers.** Published. "On the front page" is the narrower set.
- **Single-article / multi-article.** A published story with exactly one / at least two public articles.
- **Multi-source.** A published story with at least two unique news sources among its public articles.
- **Unique news source of a public article** (`source_identity`), first match wins: the `ingest.dim_article.publisher_code` whose `canonical_url` is the article URL; the publisher whose `dim_publisher_domain` equals the article host or its registrable domain; `outlet:<outlet_key>`; `domain:<fact_article.domain>`. ABC News on two websites and Axios on two feeds are one source each.
- **Last updated.** The latest of `dim_story.created_at`, the newest `cluster.fact_audit.occurred_at` for its event, and the newest Management change on it.
- **Waiting count of a story.** Memberships with `state = 'PENDING'` and that `event_key`.

## News sources

- **News source.** One current `ingest.dim_publisher` (`publisher_code`). Its feeds are current `ingest.dim_source` rows; its websites are `ingest.dim_publisher_domain` rows. A feed is not a news source: Axios has two feeds and is one news source.
- **Approved.** At least one current feed with `approved = TRUE`. A new source starts from `news-rater.ingest.sources[n].approved`. An administrator can approve from `/management/news-sources`. Restarting the API does not take that approval back.
- **Waiting for approval.** Current feeds exist and none is approved.
- **Disabled.** No current feed has `enabled = TRUE`.
- **Collecting.** A current feed with `approved` and `enabled` (the `ClusterStore.granted` and `IngestFeedService` rule). Only these articles can be published.
- **Active.** Collecting, and at least one article collected in the last 24 hours.
- **Rated.** At least one website has a counted lean: a `PUBLIC.dim_outlet` row with a Left, Center, or Right side, else the latest non-abstain `lean.proposal` (the `BiasDistributionService.countedBias` order). Unrated otherwise. A proposal is labeled as one and is not a measurement.
- **Possible duplicate.** Two different `publisher_code` values whose websites share a registrable domain, or whose names match after case-folding and dropping a leading "the". Feeds and websites of one publisher are never duplicates. Nothing is merged automatically.
- **Collection health.** Paused when `news-rater.flags.ingest` is off. Not collecting when no feed is approved and enabled. Failing when the newest finished run of any collecting feed failed and the one before it failed too. Delayed when a collecting feed has had no successful run for three poll intervals (`news-rater.ingest.poll-delay`). Working otherwise.

## Overview: what's on the website

| Metric | Definition |
| --- | --- |
| Published stories | Count of published stories. |
| Published articles | Count of `PUBLIC.fact_article` rows on published stories. |
| Articles collected | Count of `ingest.dim_article`; the second line is the last 24 hours. |
| Stories with multiple news sources | Count of multi-source stories. |
| Articles waiting for review | Count of `PENDING` memberships. |
| Active news sources | Count of active news sources, shown with the approved count. |

The funnel under these is collected, grouped, waiting for review, left out, published. A published-article count close to the published-story count is a real signal (most stories have one article), not a counting error.

## Political coverage

The lean belongs to the news source. It does not describe the article.

- **Counted lean of an article.** `BiasDistributionService.countedBias(article, proposals.latestNonAbstain())`. Null means unrated.
- **Three-way fold.** Left = `LEFT` + `LEAN_LEFT`. Center = `CENTER`. Right = `LEAN_RIGHT` + `RIGHT` (`Bias.side()`).
- **By article.** `BiasDistributionService.compute(public articles of the story, proposals)`. This is the call `StoryService.get` makes, so Management equals the public bar by construction.
- **By unique news source.** One entry per `source_identity`, counted with the lean of its first article in story order, then the same rounding. It answers "how many different news sources from each side", where by article answers "how much of the coverage".
- **Unrated.** Outside the percentage base in both views and counted separately.
- **Rounding.** Three-way is the public rule: Left and Center are rounded, Right takes the remainder, and an overflow goes back to Center, then Left. So a zero count is 0% and the three percents sum to 100 whenever anything is rated (`BiasDistributionServiceTest`, `BiasDistributionPropertiesTest`). Five-way nests inside it: the Left percent is split between `LEFT` and `LEAN_LEFT` in proportion to their counts by largest remainder (only a lean with a nonzero count can receive a leftover point; ties go to the larger count, then `LEFT`), Center is unchanged, and the Right percent is split between `LEAN_RIGHT` and `RIGHT` the same way. The five sum to 100, each pair sums to its side, and a zero count is 0%. Five-way `pct` is null only when nothing is rated.
- **States.** No rated news source: "No political ratings are available for these news sources yet." One: "Only one rated news source is covering this story. More sources are needed to compare perspectives." Two or more: the bars.
- **Whole site.** The same computation over every public article on published stories.
- **When it changes.** Coverage is computed when it is read, from current public articles, the catalog, and proposals. It changes whenever membership, visibility, or a rating changes. `cluster.fact_distribution` is the history of changes and is not the current value. Stories published before V11 have no history row; the monitoring job writes one `BASELINE` row for each when it first runs.

## Algorithm performance

Three kinds of measurement stay apart: changes in incoming articles, changes in grouping behavior, and verified accuracy. A change in behavior is not evidence that accuracy changed, and a similarity score is never treated as accuracy.

### Grouping behavior

Measured from the decision log, `cluster.fact_audit` rows with `actor = 'cluster'`, which human corrections do not rewrite. A decision is `CREATE`, `ASSIGN`, `DEDUPE`, or `REVIEW`, bucketed by `occurred_at`.

| Code | Definition |
| --- | --- |
| `started_new` | `CREATE` decisions. |
| `joined_existing` | `ASSIGN` + `DEDUPE` decisions. |
| `held_for_review_share` | `REVIEW` / all decisions. |
| `single_article_share` | Of groups opened by `CREATE` in the bucket, the share with no `ASSIGN` or `DEDUPE` into that event within 48 hours. A bucket is final 48 hours after it ends; until then it is drawn as "still forming". |
| `average_story_size`, `median_story_size`, `largest_story` | Over the same groups: 1 + joins within 48 hours. |
| `multi_source_share` | Over the same groups: more than one `publisher_code` among the core and its 48-hour joins. |
| `similarity_within` | Mean hashing-v1 cosine of `ASSIGN` decisions (`fact_trace` rank 0). From V11 onward. |
| `similarity_between` | Mean cosine of the best candidate not chosen on `CREATE` decisions (`fact_trace` rank 1, `chosen = FALSE`). From V11 onward. |
| `moved_between` | Administrator moves (`REASSIGN`, Management `MOVE_ARTICLE`). |
| `borderline_share` | `ASSIGN` decisions with object score in [0.8, 0.9) and not identical / all `ASSIGN`. |
| `decision_confidence` | Not available. The engine makes yes or no decisions; `dim_event.confidence` is the constant 1. `borderline_share` and `held_for_review_share` are the real substitutes. |
| `possible_incorrect_merges` | Borderline automatic members not yet confirmed by a review. |
| `possible_missed_matches` | Pairs of groups opened within 48 hours whose cores pass the engine's own hold rule (a shared object token and at least two shared content tokens), not yet answered "different". |
| `processing_failures` | (`UNPUBLISHABLE` + all-zero vectors) / articles seen. This is the "embedding generation failures" threshold: hashing-v1 runs locally and cannot otherwise fail. |
| `decision_time` | Mean `elapsed_ms` of `fact_trace` rank 0. From V11 onward. |

The Overview shows the current state instead: of published stories, the share with one article and the mean article count.

### Incoming articles

| Code | Definition |
| --- | --- |
| `articles_collected` | `dim_article` rows by `inserted_at`. |
| `articles_per_source` | Collected / active news sources in the bucket. |
| `top_source_share` | Largest single news source share of collected articles. |
| `source_mix_change` | Total variation distance between the news source shares in the window and in the baseline: 0 is the same mix, 1 is no overlap. |
| `active_sources` | News sources with at least one article in the bucket. |
| `headline_words` | Mean words per collected headline. Stand-in for article length. |
| `article_length`, `missing_content` | Not available: the text is not collected. |
| `topic_mix` | Not available: the server assigns no topics (home page desks are matched in the browser). |
| `vocabulary_change` | Share of content tokens in the window's headlines that never appear in the baseline. Stand-in for topic and embedding change. |
| `embedding_distribution` | Not available: hashing-v1 is a fixed word hash, not a learned model, so it has no distribution of its own. |
| `missing_headlines` | (`REJECT` observations + collected rows whose headline is now null) / items seen by collection. |
| `missing_photos` | Collected rows with no `image_url` / collected. |
| `duplicate_articles` | `DEDUPE` / decisions. |

### Verified accuracy

Accuracy comes only from administrator answers in the daily review. "Are these articles reporting on the same event?" Yes, same event; No, different events; or I'm not sure.

- **Sampling.** Each day the sampler draws `news-rater.evaluation.daily-pairs` pairs (default 15, allowed 10 to 20) from the last 7 days of decisions. About two thirds are representative: `RANDOM_GROUPED` is a uniform random pair of articles in the same group; `RANDOM_SEPARATED` is a uniform random pair of an article and a candidate group core the engine scored (`fact_trace` rank ≥ 1) and did not assign. The rest are targeted: `BORDERLINE`, `LOW_CONFIDENCE` (held), and `POSSIBLE_MISSED_MATCH`. Each pair stores both article ids, the prediction (same group or not), the hashing-v1 cosine, the object score, the algorithm version, the sampling method, and the stratum population that day.
- **What counts.** Only representative pairs answered same or different. "I'm not sure" is stored and excluded. Targeted pairs are reported apart and never enter precision or recall. An unreviewed decision is never counted as correct. The prediction is hidden until the pair is answered.
- **Estimates.** For stratum s and day d, with population N, answered n, and same-event answers y: T_s = Σ_d N·y/n.
  - Correctly grouped articles (pairwise precision) = T_grouped / Σ_d N_grouped.
  - Recall = T_grouped / (T_grouped + T_separated). Missed matches = 1 − recall.
  - F1 = 2PR / (P + R).
  - Incorrect merges = grouped pairs answered different; incorrect splits = separated pairs answered same; each shown as an observed count and an estimated rate.
  - Pairs the engine never scored as candidates are assumed to be different events. That is a stated limit, not a measurement.
- **Minimum sample.** Precision needs `news-rater.evaluation.min-reviews` (default 30) answered grouped pairs in the window. Recall and F1 also need 30 answered separated pairs. Below that every value is null and the UI says "More reviews are needed before we can measure accuracy." with the count and a "Review articles" button. A 95% Wilson interval is shown beside each value.
- **Datasets.** Rolling: answers from the selected window. Benchmark: the first `news-rater.evaluation.benchmark-size` (default 200) answered representative pairs, then frozen. Each algorithm version is scored on the benchmark once, by replaying its decision for the later article of each pair against a one-article group made from the earlier one. Benchmark scores compare versions with each other and are not live accuracy.

### Stories I corrected

Distinct stories that received at least one grouping correction in the window, divided by distinct stories that received any administrator review verdict in the window, in the same scope. The rate is null when no story was reviewed. Total correction actions are counted separately.

- **Grouping correction.** Overrides an automatic grouping decision: removing an automatically grouped article, adding or moving an article, separating articles, combining stories.
- **Review verdict that is not a correction.** Approving or rejecting a held article, confirming an article belongs, marking similar stories as different, and "I'm not sure". The algorithm asked; it was not wrong.
- **Not a review.** Hiding, publishing, and editing a headline are editorial and stay out of both counts.

The verdict, the original algorithm decision, its scores, and the version are stored together in `cluster.fact_correction`. Corrections made before V12 are copied from `cluster.fact_audit` with `backfilled = TRUE`.

## Changes in performance

Each metric is compared with a rolling baseline and gets one status: Working normally, Worth checking, Needs attention, or More data needed.

- **Windows.** Current is the selected range (default 7 days). Baseline is the 28 days before it (`news-rater.monitoring.baseline-days`). Ratios are pooled (sum of numerators over sum of denominators), so a busy day weighs more than a quiet one. Volume metrics compare each day with the median of the same weekday over the baseline, which absorbs weekends.
- **More data needed.** The current window or the baseline has fewer than `min-daily-decisions` (50) decisions per day on average, fewer than `min-cohort-stories` (30) groups, fewer than 7 days of history, or fewer than `min-reviews` answers for an accuracy metric.
- **Worth checking.** The current window crosses its threshold, but fewer than `sustained-days` (3) of the last `sustained-window` (4) complete days cross it.
- **Needs attention.** The current window crosses its threshold and at least 3 of the last 4 complete days cross it. A single breaking-news day cannot trigger it.
- **Initial thresholds** (`news-rater.monitoring.drift.*`, to be calibrated on real history):

| Property | Default | Alert when |
| --- | --- | --- |
| `single-article-share-points` | 10 | single-article share rises by at least 10 percentage points |
| `average-size-drop` | 0.25 | average story size falls by at least 25% |
| `precision-drop-points` | 3 | verified precision falls by at least 3 points |
| `recall-drop-points` | 5 | verified recall falls by at least 5 points |
| `correction-rate-multiplier` | 2.0 | Stories I corrected at least doubles (and at least 20 stories reviewed) |
| `processing-failure-rate` | 0.01 | processing failures exceed 1% |

- **An alert names** the metric, its category (incoming articles, grouping behavior, confirmed accuracy, or collection and infrastructure), when it started, the previous and current values with samples, the affected articles, contributing factors (volume change, news source mix, a source that stopped, collection failures, a version change, vocabulary change), the version change if one falls in the window, and up to five example stories.
- **Nothing changes automatically.** An alert never retrains, changes a threshold, or changes clustering.
- **Storage.** `MonitoringJob` writes `cluster.fact_monitor_point` (one row per metric, bucket size, and bucket start) and `cluster.fact_monitor_alert`. It runs on its own schedule, in its own transaction, and catches every error, so it cannot stop collection, grouping, or publishing. Points computed later from timestamped rows carry `backfilled = TRUE`. Metrics that depend on state that was never recorded start at the first run.
- **The log alert.** `cluster.drift` in `ClusterWatchService` counts only grouping corrections from `cluster.fact_correction` over automatic `ASSIGN` and `CREATE`. Rejecting held articles no longer counts.

## System health

One status per process, checked in this order: Paused, Failed, Delayed, Running, Waiting for data, Working normally. Completed and failed tasks cover the last 24 hours.

| Process | Source | Status rules |
| --- | --- | --- |
| Article collection | `ingest.fact_ingestion_run`, `news-rater.flags.ingest` | Paused: flag off. Failed: the newest run of at least half the collecting feeds failed. Delayed: a collecting feed failing twice in a row, or with no success for three poll intervals. Running: a run started inside the lease time with no `finished_at`. Waiting for data: no collecting feed or no run since start. |
| Article processing | Grouping pass, `fact_membership` | Same pass as grouping. Failed when processing failures exceed 1% over the last 24 hours. |
| Embedding generation | `fact_run.cache_hits`, `fact_feature` | Same pass as grouping. hashing-v1 is local and only fails with processing. |
| Article grouping | `cluster.fact_run`, `cluster.fact_job_run`, `ClusterWatchService` lag | Paused: `news-rater.flags.cluster` off. Failed: a recorded pass failure in the last three poll intervals, or no pass for ten poll intervals after start. Delayed: lag above `news-rater.cluster.lag-alert`, or no pass for three poll intervals. Waiting for data: before the first pass. |
| Political coverage | Computed on read; `fact_distribution` history | Failed when the coverage query fails. Delayed when a published group's member version has no history row ten minutes after it changed. |
| Publishing | `ClusterStore.heldEvents()` | Delayed when a group with a grouped article from a collecting feed has had no story for three poll intervals. |
| Real-time updates | `ManagementEvents` | Failed when sends to every open browser failed in the last 5 minutes. Waiting for data with no event yet. Shows open connections. |
| Database | `SELECT 1` | Failed on error. Delayed above one second. |

## Real-time

`GET /api/management/events` is a server-sent event stream for an administrator. It sends `ready` as soon as it opens, so the browser knows it is connected, a comment every 15 seconds so proxies keep it open, and `change` events whose data is a `ManagementLiveEvent`. Sends run on a separate executor and never block collection or grouping. The page shows one state at a time: Connecting, Live, Trying to reconnect, Offline, or Paused. Pausing stops page updates only; article collection and publishing keep running.

## Words

| Say | Not | Note |
| --- | --- | --- |
| Story | briefing, cluster, event | `event` only in technical details |
| Article | headline (as a noun for an item) | The headline is the article's title |
| News source | publication, outlet, publisher, feed | A feed is technical detail of a news source |
| Political coverage | bias distribution, catalog mix | |
| Unrated | untracked | |
| Lean left, Lean right | LEAN_LEFT, middle left | |
| Needs review | review queue | |
| Waiting for review (articles), Waiting for approval (news sources) | pending | Different states |
| Article grouping | clustering (the process) | The nav item is Stories |
| Articles collected | headlines stored | The text is not stored |
| Read-only mode | production changes are off | |
| Stories I corrected | manual correction rate | Only with the definition above |
| Recent activity | activity logs | |
| Algorithm performance, Changes in performance | model performance, model drift | |
| Last updated, Last successful update | last successful execution | |
| Items waiting, Failed tasks, Completed tasks | queue depth, failed jobs, successful runs | |
| More reviews needed | insufficient evaluation data | |
| Trying to reconnect | reconnecting | |
