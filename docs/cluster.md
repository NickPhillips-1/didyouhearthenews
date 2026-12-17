# Clustering

Headline clustering groups permitted ingest rows into private events and, when the source is approved, into one `CLUSTERED` story. It does not fetch pages and it does not call a model. Paste still goes through `StoryService.create`. `FeedStoryOpener` does not call `openHeadline`.

## Assessment

`ingest.dim_publisher` and `dim_publisher_domain` are the outlet. `PUBLIC.dim_outlet` is the demo lean used only to arrange coverage. Lean proposals stay in schema `lean` and still do not write `dim_outlet`.

`ingest.fact_article` is the corpus. A national desk with a stored document is approved. Associated Press, Reuters, the Wall Street Journal, USA Today, and National Review stay unapproved. Grants are `headline` and `image_url` only. A public feed is not a grant. Off-domain items may have a null `canonical_url`. Headlines are `VARCHAR(4000)`.

`PUBLIC.dim_story.origin` allows `CLUSTERED`. The job writes that origin through `StoryService.openClustered` and `syncClustered`, and only for a current source with `approved` and `enabled` set. Unapproved rows are clustered and held. They are not copied onto `dim_story`.

Latest stays a headline list. The coverage bar under a headline is that one outlet. A Latest link opens the clustered briefing when this headline is an approved member of that published event. Otherwise it opens the briefing whose title is that headline. A headline waiting on review stays in the list and does not open a story. A headline with neither is opened through story create. It does not use side headlines.

## Object rule

The prototype is the first article of a new event. Later headlines are scored against its embedding, action lemma, object, and confirmed entities.

The action is a lemma. `passes`, `passed`, `approves`, and `approved` are one lemma. `signs` and `signed` are another. The object is the content tokens that remain after the institution, the lemma, people, places, and titles. The same lemma and the same object can assign. The same lemma and a different object cannot: two Senate bills, two Supreme Court rejections, and two executive orders stay apart. A later different lemma with the same object, such as a bill that was passed and then signed, assigns when the object sets match. It does not open a second story.

Place conflict is containment. Tokyo against Japan is the same place. Texas against Ohio conflicts. Names are case-folded. A span is a person only when it is in the people list. Person overlap alone cannot assign. Identical normalized headlines assign, including Title Case against sentence case.

A candidate that is not strong enough to assign waits on that event. A new event is opened only when no candidate shares an object token or the content-token floor. Cosine is recorded and is not the cutoff. On `hashing-v1`, "senate passes an aviation bill" against "senate passes a social media bill" scores `0.30`, and "fed raises interest rates" against "central bank lifts borrowing costs" scores `0.00`.

## Fixture

`backend/src/test/resources/cluster/events.jsonl`, checked by `ClusterEvaluationTest`. On this authored set the auto-assign precision is 1, recall on pairs labeled assign is 1, cluster purity is 1, and the incorrect-merge count is 0. Incorrect splits are 0. Six of the 19 headlines go to review. Each content hash is embedded once (two cache hits for the repeated aviation headline). A second run creates no stories. The run finishes in well under two seconds.

These thresholds are valid for this set. They are not a claim about the open web.

## Cost

One local hash per new headline. The vector is cached on the content hash. There is no network spend and no model call. Candidate lookup uses the posting list, not a scan of history, and scores at most 25 events: a 48-hour window, plus out to 7 days when the object or the action lemma already matches.

`news-rater.flags.cluster` stays off on the flag class and in the canary profile. The main file turns it on. Nothing is published until a source is approved.

## Limits

Headline grants only, so names, places, and actions come from the checked-in lists, not a general entity model. `hashing-v1` is a cached local vector, not a transformer. Sources that are still unapproved are clustered and held. Manual paste is not reclustered. Review at `/review` is local and unauthenticated; the actor is the `X-Reviewer-Id` header, defaulting to `local`. Cross-outlet wire copies stay in the cluster audit and are named in the overview. The clustered bar counts every article, the same list the paste bar counts. `ArticleImageBackfill` skips `CLUSTERED` rows, so those pages are not fetched. The granted feed image is copied onto the article when the cluster publishes, and again when a photo arrives on a briefing that was stored without one. A logo, pixel, or share default stays off the card. A stronger embedder can replace `Embedder` under a new version when there is permitted text worth the cost.
