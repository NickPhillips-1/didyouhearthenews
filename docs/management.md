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
- **On the front page.** Published, and placed on the home page for a signed-out reader on For you with no search, by the same selection function the home page uses (`frontPageStoryIds`). That function builds the finite edition in `edition()`: ranked by latest report or editorial change, then briefing date, with reviewed impact and evidence bonuses when notes exist. It keeps at most three top stories, two uneven-coverage stories, and six desks of four. A title is used once. Latest is a feed of articles and is not part of this set. The browser computes it from `StoryApiService.list()`; the backend only filters by those ids.
- **Visible to readers.** Published. "On the front page" is the narrower set.
- **Single-article / multi-article.** A published story with exactly one / at least two public articles.
- **Multi-source.** A published story with at least two unique news sources among its public articles.
- **Unique news source of a public article** (`source_identity`), first match wins: the `ingest.dim_article.publisher_code` whose `canonical_url` is the article URL; the publisher whose `dim_publisher_domain` equals the article host or its registrable domain; `outlet:<outlet_key>`; `domain:<fact_article.domain>`. ABC News on two websites and Axios on two feeds are one source each.
- **Last updated.** The latest of `dim_story.created_at`, the newest `cluster.fact_audit.occurred_at` for its event, and the newest Management change on it.
- **Waiting count of a story.** Memberships with `state = 'PENDING'` and that `event_key`.
- **Review status on the Stories desk.** Derived when the list is read, not stored as its own column. Grouping issue: `possibleMistakes > 0`. Needs review: `waitingCount > 0` and no grouping issue. Not reviewed: everything else. Published does not imply reviewed. There is no Reviewed status until an administrator records a verdict; marking a story reviewed is not a separate switch.
- **Grouping confidence.** Not recorded. `dim_event.confidence` is a constant and is not shown. The Stories column says it is not recorded. Similarity and subject scores appear only where `cluster.fact_trace` or the membership row stored them.
- **Story development.** `GET /api/management/stories/{ref}/development` with `metric` `articles`, `sources`, `coverage`, or `confidence`, and `range` `1h`, `24h`, `7d`, or `all`. Articles and unique news sources are running totals of `cluster.fact_audit` rows with action `CREATE`, `ASSIGN`, or `DEDUPE` for that event, ordered by `occurred_at`. A news source counts only when `cluster.fact_feature.publisher_code` is stored. Political coverage is the precise Left/Center/Right share of the stored five-way counts (`left_count + lean_left_count`, and the same for Right) when `tracked` is positive, returned as a ratio. The stored whole-number percents are not used. Rows with nothing rated are omitted, not drawn as zero. `confidence` is always unavailable (`NO_CONFIDENCE`). A story with no event, or no matching rows, is `NO_HISTORY`. A range that contains none of the recorded points is `NONE_IN_RANGE`. Points are not interpolated.
- **Front page placement.** Still the home page edition for a signed-out reader on For you with no search (`frontPageStoryIds`). The desk can filter to it. It is not an administrator switch.

## News sources

- **News source.** One current `ingest.dim_publisher` (`publisher_code`). Its feeds are current `ingest.dim_source` rows; its websites are `ingest.dim_publisher_domain` rows. A feed is not a news source: Axios has two feeds and is one news source.
- **Approved.** At least one current feed with `approved = TRUE`. A new source starts from `news-rater.ingest.sources[n].approved`, or stays unapproved when an administrator adds it. An administrator can approve from `/management/news-sources`. Restarting the API does not take that approval back. Rejected means an administrator turned the feed down (`rejected_at`). Existing articles stay.
- **Waiting for approval.** Current feeds exist, none is approved, and none is rejected.
- **Disabled.** No current feed has `enabled = TRUE`.
- **Collecting.** A current feed with `approved` and `enabled` (the `ClusterStore.granted` and `IngestFeedService` rule). Only these articles can be published.
- **Paused.** The ingest flag is off, or an administrator paused the source (`paused_by_admin`). Pausing does not delete or unpublish articles. A pause is kept when the API restarts.
- **Active.** Collecting, and at least one article collected in the last 24 hours.
- **Rated.** The publication's counted lean: a `PUBLIC.dim_outlet` row with a Left, Center, or Right side for one of its websites, else the latest non-abstain `lean.proposal`. Unrated otherwise. A proposal is labeled as one and is not a measurement. An administrator review stores evidence in `ingest.fact_source_rating` and, when it names a side, writes that side on `dim_outlet`. Leaving a source unrated does not invent a Center rating.
- **Possible duplicate.** Two different `publisher_code` values whose websites share a registrable domain, or whose names match after case-folding and dropping a leading "the". Feeds and websites of one publisher are never duplicates. Nothing is merged automatically.
- **Articles collected.** Rows in `ingest.dim_article` for the publication.
- **Articles discovered, duplicates skipped, articles rejected.** Counts of `ingest.fact_article_observation` outcomes (`UPDATED` + `UNCHANGED` + `REJECT`, then `UNCHANGED`, then `REJECT`). Null when no observation was recorded. They are not forced to equal the collected count.
- **Articles published.** Public articles on a published story whose collected copy (`canonical_url`) belongs to this publication. A public article matched only by website is **attributed**, not published and not collected.
- **Articles unpublished.** Collected copies that sit on a hidden story. There is no separate deletion log.
- **Contribution.** Published articles from this publication divided by every public article on published stories. Null when the site has none. The busiest publication's share of collected articles is `topSharePct`. `sourcesForHalf` is how many publications, largest first, cover half of collected articles. Volume is not a credibility score.
- **Collection health.** `NOT_CONFIGURED` when no feed has an endpoint. `PAUSED` when ingest is off or the source is paused. `NOT_ENOUGH_DATA` when it is not on a schedule yet, or it is collecting and has never finished a run. `FAILING` when a collecting feed's consecutive finished failures reach `news-rater.management.source-health.failure-streak` (default 2). `DELAYED` when a collecting feed's last success is older than `delay-intervals` (default 3) of that feed's own `poll_interval_seconds`, or the platform poll when the feed has none. `HEALTHY` otherwise, including a success that stored no new article. Thresholds are per schedule, not per silence.

## Overview: what's on the website

| Metric | Definition |
| --- | --- |
| Published stories | Count of published stories. |
| Published articles | Count of `PUBLIC.fact_article` rows on published stories. |
| Articles collected | Count of `ingest.dim_article`; the second line is the last 24 hours. |
| Stories with multiple news sources | Count of multi-source stories. |
| Articles waiting for review | Count of `PENDING` memberships. |
| Active news sources | Count of active news sources, shown with the approved count. |

The Overview page is a wide monitoring desk: live totals across the top, a full-width Website performance chart, then attention, political coverage, and clustering. News processing lives on System health. Recent activity is its own page. The chart under the totals is a running total, not the old funnel. A published-article count close to the published-story count is a real signal (most stories have one article), not a counting error.

`GET /api/management/dashboard/chart` is the Overview line. `published_stories` and `published_articles` are running totals of published stories (and their public articles) that existed by each bucket, from `created_at`. `articles_collected` is a running total of `ingest.dim_article`. `active_news_sources` uses stored monitoring points when they exist and leaves gaps when a bucket was not measured. `political_coverage` is the Left/Center/Right share of articles on stories that existed by each bucket, using current publication ratings and precise ratios (`count / rated`). It is not the recorded snapshot series. Equal shares are not a measure of accuracy. `changePct` is omitted when the previous value is zero.

## Political coverage

The lean belongs to the news source. It does not describe the article. An even mix is not evidence of neutrality, accuracy, or unbiased reporting.

- **Counted lean of an article.** `BiasDistributionService.countedBias(article, proposals.latestNonAbstain())`. Null means unrated. The same article id, or the same URL when it has no id, is counted once.
- **Three-way fold.** Left = `LEFT` + `LEAN_LEFT`. Center = `CENTER`. Right = `LEAN_RIGHT` + `RIGHT`. Lean is combined only for that presentation.
- **By article.** Each article counts once, using its publication rating.
- **By unique news source.** One entry per `source_identity` in the selected scope. A source that publishes many articles still counts once.
- **By story.** Each story’s article mix is calculated first, then those mixes are averaged with equal weight. A story with nothing in the denominator is left out. It is not treated as Center. On the rated base, a partially rated story uses only its rated articles. On the all-articles base, unrated is part of that story’s mix.
- **Denominators.** `rated` (the default) leaves unrated items out of the percentages and reports them beside the bar. `all` includes unrated as its own category. Unrated is never folded into Center.
- **Precise percents.** Management display uses `precise-v1`: `count / denominator * 100`, full precision on the wire, one decimal only in the UI. Equal counts stay equal. Displayed percents may add to 99.9 or 100.1. Nothing is given an extra point so the total becomes 100. A zero denominator is null, and the UI says “Not enough data”.
- **Public bar.** `BiasDistributionDto` still uses whole percents that sum to 100, with the remainder on Right. That is what readers see. The Stories list prints `leftShare`, `centerShare`, and `rightShare` from the same counts when those fields are present. The Overview chart uses the same precise ratio. Story development reads the stored five-way counts and folds them, instead of the stored whole percents.
- **Integer five-way.** `fiveWay.pct` is still nested inside the public three-way percents. `precise` is the display value.
- **States.** No rated news source: not enough data. One rated source and two or more still use `NO_RATINGS`, `ONE_RATED_SOURCE`, and `COMPARABLE`.
- **Gaps.** Counts of stories with no rated articles, one, two, or three political categories, any unrated source, or high source concentration (at least three articles and one source at least half of them). A story can be in more than one. These are coverage characteristics, not a finding of bias.
- **History.** `GET /api/management/coverage/history` reads `cluster.fact_distribution`. `recorded` uses the counts stored at the time and does not change when a publication rating changes later. `current_ratings` is only the live reading; past days are not rebuilt from today’s ratings. Unique-source history was not stored, so that metric is `NOT_RECORDED`. `method_version` on the snapshot row stays `public-remainder-v1` for the integer percent columns.
- **Whole site.** The same computation over every public article on the stories in scope. Summing story article counts equals the scoped article total. Unique sources are the set of identities, so they are not the sum of per-story source counts.
- **When it changes.** Coverage is computed when it is read. `cluster.fact_distribution` is the history, not the current value. Rating changes are already written as administrator actions and a new distribution snapshot; older snapshots stay as they were.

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

Accuracy comes only from administrator answers in the daily review. "Do these articles cover the same event?" Same event, different events, unsure, or skip. Skip is stored, counts toward the day's progress, and is excluded from precision and recall the same way unsure is. The day's correct and incorrect counts compare those answers with the prediction stored when the pair was drawn. They describe that sample only. They are not precision or recall.

- **Sampling.** Each day the sampler draws `news-rater.evaluation.daily-pairs` pairs (default 20, allowed 10 to 20) from the last 7 days of decisions. About two thirds are representative: `RANDOM_GROUPED` is a uniform random pair of articles in the same group; `RANDOM_SEPARATED` is a uniform random pair of an article and a candidate group core the engine scored (`fact_trace` rank ≥ 1) and did not assign. The rest are targeted: `BORDERLINE`, `LOW_CONFIDENCE` (held), and `POSSIBLE_MISSED_MATCH`. Each pair stores both article ids, the prediction (same group or not), the hashing-v1 cosine, the object score, the algorithm version, the sampling method, and the stratum population that day.
- **What counts.** Only representative pairs answered same or different. "Unsure" and "Skip" are stored and excluded. Targeted pairs are reported apart and never enter precision or recall. An unreviewed decision is never counted as correct. The prediction is hidden until the pair is answered. A similarity score is not a correct or incorrect mark.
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

- **Windows.** Current is the selected range (default 7 days, or 1D, 1W, 1M, 3M, or all on the page). The rolling baseline asks for the 28 days before it (`news-rater.monitoring.baseline-days`). Previous period uses the equal-length span before the current window. Previous algorithm version uses that version's time on the clock. The fixed test set is not a time baseline. Ratios are pooled (sum of numerators over sum of denominators). A baseline is complete only when stored measurements cover the whole requested span. A shorter history is reported as the days it actually covers and is never called stable.
- **More data needed.** The baseline is incomplete, the current window or the baseline has fewer than `min-daily-decisions` (50) decisions per day on average, fewer than `min-cohort-stories` (30) groups, fewer than 7 days of history, or fewer than `min-reviews` answers for an accuracy metric.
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

## Needs review

The inbox is every item a person still has to look at: a held article (`MAY_BELONG_TOGETHER`), a borderline member (`MAY_BE_WRONG`), a possible duplicate pair (`POSSIBLE_DUPLICATES`), a news source blocking grouped articles (`WAITING_FOR_APPROVAL`), and a collecting news source with no political rating (`NEEDS_RATING`). One id is one issue. The id is `held-<membership>`, `borderline-<membership>`, `similar-<event>-<event>`, `approval-<code>`, or `rating-<code>`.

Priority is the kind of issue and whether a published story is involved. A published story ref starts with `s`. It is not a similarity score and it is not a claim that the grouping is wrong.

| Priority | Rule |
| --- | --- |
| High | `MAY_BE_WRONG` on a published story. `POSSIBLE_DUPLICATES` when at least one story is published. |
| Medium | The same two kinds before anything is published. `MAY_BELONG_TOGETHER` when the candidate story is published. `WAITING_FOR_APPROVAL`. |
| Low | `MAY_BELONG_TOGETHER` on a group readers cannot open. `NEEDS_RATING`. A missing rating does not change which articles were grouped. |

The inbox is ordered by that priority, then flagged time, then id. `reviewedToday` counts `fact_correction` rows with `review_verdict` since local midnight, ignoring reversed rows. `correctionsToday` counts `grouping_correction` rows the same way. Completed reviews are those rows, newest first. A later decision inserts a new row. Nothing rewrites the earlier one.

An empty inbox means nothing is flagged. It does not mean the grouping is accurate. Accuracy stays on Algorithm performance and still requires the minimum number of representative answers.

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
| Recent activity | activity logs | The timeline groups records that share a stored correlation id or ingest run. It does not group by time. A political-coverage row is omitted when every stored count and percent matches the previous row. `cluster.fact_config_audit` and the other audit tables are append-only; the page cannot edit or delete them. Diagnostic task rows in `cluster.fact_job_run` are not the audit history. |
| Algorithm performance, Model drift | model performance | Model drift is the tab for input, grouping behavior, and verified performance. It is not one drift score. |
| Last updated, Last successful update | last successful execution | |
| Items waiting, Failed tasks, Completed tasks | queue depth, failed jobs, successful runs | |
| More reviews needed | insufficient evaluation data | |
| Trying to reconnect | reconnecting | |
