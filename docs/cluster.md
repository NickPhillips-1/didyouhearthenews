# Clustering

Headline clustering groups permitted ingest rows into private events and, when the source is approved, into one `CLUSTERED` story. It does not fetch pages and it does not call a model. Paste still goes through `StoryService.create`. `FeedStoryOpener` does not call `openHeadline`.

## Assessment

`ingest.dim_publisher` and `dim_publisher_domain` are the outlet. `PUBLIC.dim_outlet` is the demo lean used only to arrange coverage. Lean proposals stay in schema `lean` and still do not write `dim_outlet`.

`ingest.fact_article` is the corpus. A national desk with a stored document is approved. Associated Press, Reuters, the Wall Street Journal, USA Today, and National Review stay unapproved. Grants are `headline` and `image_url` only. A public feed is not a grant. Off-domain items may have a null `canonical_url`. Headlines are `VARCHAR(4000)`.

`PUBLIC.dim_story.origin` allows `CLUSTERED`. The job writes that origin through `StoryService.openClustered` and `syncClustered`, and only for a current source with `approved` and `enabled` set. Unapproved rows are clustered and held. They are not copied onto `dim_story`.

Latest stays a headline list. The coverage bar under a headline is that one outlet. A Latest link opens the clustered briefing when this headline is an approved member of that published event. Otherwise it opens the briefing whose title is that headline. A headline waiting on review stays in the list and does not open the candidate event. It still opens the briefing whose title is that headline, or is opened through story create. It does not use side headlines.

## Object rule

The prototype is the first article of a new event. Later headlines are scored against its embedding, action lemma, object, and confirmed entities.

The action is a lemma. `passes`, `passed`, `approves`, and `approved` are one lemma. `signs` and `signed` are another. The object is the content tokens that remain after the institution, the lemma, people, places, and titles. The same lemma and the same object can assign. The same lemma and a different object cannot: two Senate bills, two Supreme Court rejections, and two executive orders stay apart. A later different lemma with the same object, such as a bill that was passed and then signed, assigns when the object sets match. It does not open a second story.

Place conflict is containment. Tokyo against Japan is the same place. Texas against Ohio conflicts. Names are case-folded. A span is a person only when it is in the people list. Person overlap alone cannot assign. Identical normalized headlines assign, including Title Case against sentence case.

A candidate waits when it is a near miss: the same action and a shared subject word, at least two shared subject words, a subject overlap of 0.5, a place conflict, or a person as the only shared name. One shared word, such as a country name, is not a near miss. That headline opens its own story. Waiting articles that are no longer near misses are released on the next pass and scored again. Cosine is recorded and is not the cutoff. On `hashing-v1`, "senate passes an aviation bill" against "senate passes a social media bill" scores `0.30` and waits, because both are the action `pass` and both name a bill. "fed raises interest rates" against "central bank lifts borrowing costs" scores `0.00`.

An answer on a held article is remembered on that story only, in `cluster.fact_lesson`. "These belong together" stores that article's subject and action. A later headline that agrees with the accepted subject, at the same 0.8 object bar, can join the story. Place conflict, a person-only overlap, and the 7-day window still keep it out. "These are different stories" stores that subject as a block: a later headline that agrees with it does not join this story and is not held against it. The answered article itself is not scored again. "I'm not sure" and "Review later" store nothing. Undoing the answer sets `reversed_at`. The thresholds and `hashing-v1` do not change. The rule version is `object-rule-3`.

## Fixture

`backend/src/test/resources/cluster/events.jsonl`, checked by `ClusterEvaluationTest`. On this authored set the auto-assign precision is 1, recall on pairs labeled assign is 1, cluster purity is 1, and the incorrect-merge count is 0. Incorrect splits are 0. Six of the 19 headlines go to review. Each content hash is embedded once (two cache hits for the repeated aviation headline). A second run creates no stories. The run finishes in well under two seconds.

These thresholds are valid for this set. They are not a claim about the open web.

## Cost

One local hash per new headline. The vector is cached on the content hash. There is no network spend and no model call. Candidate lookup uses the posting list, not a scan of history, and scores at most 25 events: a 48-hour window, plus out to 7 days when the object or the action lemma already matches.

`news-rater.flags.cluster` stays off on the flag class and in the canary profile. The main file turns it on. Nothing is published until a source is approved.

## Watch

After `IngestPageWriter.apply` commits, it publishes `IngestPageApplied`. Ingest does not import `com.newsrater.cluster`. `ClusterPipeline` listens after that commit and calls `run()` when `news-rater.flags.cluster` is on. The 60-second poll stays as catch-up. `run()` skips a row that already has a membership.

An administrator watches clustering on Algorithm performance and on the Article grouping row of System health. `/management?tab=clustering` redirects to Stories. It is not on the home page. An anonymous visit goes to login. A reader who is not an administrator sees "Administrators only." `GET /api/cluster/watch` still returns the lag and drift snapshot for the log.

Lag is the oldest ingest row the pipeline is still supposed to cluster. Age uses `ingest.fact_article.updated_at`. A URL already on a pasted story stays unlabeled and is left out of that wait, as is a blank headline or URL. The alert is `news-rater.cluster.lag-alert` (default 2 minutes) while the flag is on.

Assignment drift over `news-rater.cluster.drift-window` (default 24 hours) counts `cluster.fact_correction` rows with `grouping_correction = TRUE` and no `reversed_at`, divided by automatic `ASSIGN` and `CREATE`. It alerts above `news-rater.cluster.drift-rate` (default 0.15) once there are at least `news-rater.cluster.drift-min-decisions` (default 20). Approving or rejecting a held article stays out of the numerator. The review rate from `cluster.fact_run` is on the snapshot and does not alert. The longer comparison, with baselines and verified accuracy, is the monitoring job in [cluster-watch.md](cluster-watch.md).

The process logs a warning when an alert starts and a clear line when it ends:

- `cluster.lag oldestMs=... unlabeled=...`
- `cluster.drift rate=... corrections=... decisions=... reviewRate=...`
- `cluster.lag clear`
- `cluster.drift clear`

`/actuator/health` stays up. The doctor uses that endpoint for "the process is serving."

## Limits

Headline grants only, so names, places, and actions come from the checked-in lists, not a general entity model. `hashing-v1` is a cached local vector, not a transformer. Sources that are still unapproved are clustered and held. Manual paste is not reclustered. Review is the Review queue tab on `/management`. `/review` opens that tab. It requires an administrator session. The actor is the account email. Production edits stay off until `news-rater.flags.management-writes` is true. `/management` uses that session. Cross-outlet wire copies stay in the cluster audit and are named in the overview. The clustered bar counts every article, the same list the paste bar counts. `ArticleImageBackfill` skips `CLUSTERED` rows, so those pages are not fetched. The granted feed image is copied onto the article when the cluster publishes, and again when a photo arrives on a briefing that was stored without one. A logo, pixel, or share default stays off the card. A stronger embedder can replace `Embedder` under a new version when there is permitted text worth the cost.
