# Roadmap

Did you hear the news is one event, read once. The outlets that covered it sit around that reading so a reader can open the original reporting. Outlet lean arranges the coverage. It stays in the background.

Horizons are relative: now, next, and later. There are no quarters in this repo. A bet is a reader outcome. The dependency is what has to be true before that outcome is honest.

## Now

The app runs locally. Angular 21 is `frontend/`. The Spring Boot 3 / Java 21 API is `backend/`, package `com.newsrater`. The database is an H2 file at `backend/data/newsrater`. There is no hosted deploy. A canary is a second local process with its own file. In the canary profile, ingest, clustering, and Who serves are off. The main file turns those flags on. There is no production tracer, error tracker, or traffic split. See [ops/observability.md](ops/observability.md).

### What a reader can open

| Surface | What it does | What it does not do |
| --- | --- | --- |
| Front page `/` | A finite edition: a lead with a photo, the headline and attributed dek first, then the credited rounded photo, a compact coverage bar, and a publication count. Topic sections, Latest News Stories, coverage differences, and My News Bias follow, each separated by a rule. Empty copy is "No stories yet". For you is the default. A signed-in reader with saved desks sees those title matches first on Daily Briefing and Top stories. Those two headlines are the same pictured lead. A guest with a lead photo gets a first-visit dialog. See [reader-edition.md](reader-edition.md). | Desks are keyword matches on the title (`storyTopic` in `topics.ts`). Saved desks reorder the edition. They do not replace it. Extra matches past the edition cap stay off the home page. Search still uses `/api/stories/index`. |
| Story `/stories/:id` | One briefing. The page opens on the headline and attributed dek, then the photo and coverage breakdown. Coverage comparison follows that reading, then the article track. Related briefings whose titles share two content words sit after the article. | The dek is a reviewed note, a fetched excerpt, or the headline when that is all that was stored. Coverage groups switch which collected reports are listed. The page does not fact-check claims. |
| Latest | Up to eight headlines from the last 24 hours, under the topic sections, headed Latest News Stories. A rounded photo sits beside the headline when the briefing or the feed has one. Publication count appears when that briefing is known. The bar is that one outlet. A headline that is an approved member of a published clustered story opens that briefing. | A headline still waiting for review stays in the list and does not open the candidate event. Any headline links when that briefing's title is the headline and its articles include the URL. Otherwise it is created as a one-URL story through `POST /api/stories`, then opened. |
| Search | A panel over the shell. It matches loaded briefings by title, summary, and outlet name, and it matches desk and subtopic labels. | It does not search the ingest corpus. Headlines that never became briefings are absent. |
| Account | Sign up, log in, choose at least three desks or skip, log out. `/account` shows the email, appearance (system, light, dark), and the line "This reading is free." | The session is the local API. There is no paid tier. |
| Who serves `/office` | Executive, Legislative, and Judicial as equals. Party is the roster's label. A partial roster does not say a party controls a chamber and does not draw empty seats. | House and Senate refresh needs `news-rater.congress.api-key`. An empty key skips that refresh. `office-seed` inserts the checked-in roster when the table is empty. The seed is six people. |
| How we label coverage `/rating-system` | Explains the five placements, Untracked, and the coverage bar. Opened at `/rating-system`. | This page is the methodology. It is not a catalog a reader browses to judge outlets. |
| Review queue on `/management` | The queue of headlines the clustering job did not assign. Approve, reject, merge, split, and reassign call `/api/cluster`. `/review` opens this tab. | An empty queue says "No articles are waiting for review." Production edits stay off until `news-rater.flags.management-writes` is true. |
| Watch clustering `/cluster` | Shows whether clustering is keeping up, from `GET /api/cluster/watch`. Linked from Review. | It stays off the home page and out of the reader sidebar. The flag off says "Clustering is off." |

There is no paste form. `POST /api/stories` is the manual path. A failed fetch is stored on the article and the story is still created. Those stories have origin `MANUAL`.

### What produces a briefing

Ingest is the corpus, schema `ingest`. It stores a headline and an image URL for an approved source. Excerpt, byline, and body stay null. A public feed response is not a grant. The U.S. national politics catalog is [us-politics-corpus.md](us-politics-corpus.md). A national desk with a stored document is approved so the same event can cluster. Associated Press, Reuters, the Wall Street Journal, USA Today, and National Review stay unapproved. Every stored feed in that doc still has a terms gap. The repo does not record a completed grant.

Clustering groups permitted headlines into events and, for a current source with `approved` and `enabled` set, publishes one story with origin `CLUSTERED`. The job does not fetch pages and does not call a model. The overview is `ClusterBriefing`: shared names and places from the headlines. It does not invent a place, a time, or a fact. Search still shows that overview. Home and the story page lead with an attributed excerpt, or a reviewed note when `news-rater.editorial.stories` supplies one. A clustered excerpt that only repeats the headline is flagged instead of treated as a lede. `hashing-v1` is a cached local vector. The fixture in [cluster.md](cluster.md) is an authored set. Those scores are not a claim about the open web. `news-rater.flags.cluster` is on in the main file and off in the canary profile.

Outlet lean is a demo catalog on `PUBLIC.dim_outlet`, used to arrange coverage. Schema `lean` stores headline-window reviews and proposals. Every proposal has `not_a_measurement` set. Import does not write `dim_outlet`. When the catalog has no side, the newest proposal that names a side can place the article on the bar. Untracked articles stay off the percent. Percents are of tracked articles only.

Manual stories take their home sentence from the fetched lede (`CoverageComparison.lede`). `ExtractiveSummarizer` runs on create. It is not a model.

## Next

Three bets. The first two make the reading the event the cluster already knows how to publish. The third starts a summary for each story. Latest already opens that published event when the headline is an approved member. `FeedStoryOpener` still does not open headlines on ingest.

### One reading, from the text the grant allows

A reader should be able to finish the event in one pass, then open any outlet that covered it.

Home and the story page now open on the event: headline, attributed dek, then photo. Search still shows the cluster overview. For a clustered story the collected excerpt is often the headline. The grant is `headline` and `image_url`. Clustered pages are not fetched. `ArticleImageBackfill` skips `CLUSTERED` rows. A missing lead image may be fetched once for the newest briefing.

The reading has to be composed from permitted headlines, the way `ClusterBriefing` already refuses to invent a fact. Each line still opens the outlet URL. This does not add excerpt, byline, or body.

### Show a headline only where a grant allows it

The public reading should include an outlet only when retaining and showing that headline is allowed.

[us-politics-corpus.md](us-politics-corpus.md) records a terms gap on every stored feed. A 200 from RSS or a news sitemap is not that grant. Wires with no stored document stay off the event. National Review stays unfetched because it is an opinion publication.

This depends on a written grant recorded on the source. Approving a source because a document was stored is the current operator step. It is not the grant.

If the grant answer is "not yet," Latest stays an operator view. Widening the corpus before that answer ships headlines the terms do not allow.

### Start a summary for each story

Each story should have a summary a reader can finish in one pass, then open the outlets.

The summary is composed for that reading from the text the grant allows. Today that text is the headline. `ClusterBriefing` already refuses to invent a fact. A summary of the full article waits until a grant includes the article text. Excerpt, byline, and body stay null on the stored feed, and clustered pages stay unfetched.

Home and the story page show an attributed dek from a reviewed note or a fetched excerpt. Search still shows the stored summary field. A summary of the full article waits until a grant includes that text. Reviewed notes can add paraphrases. A model cannot, unless a later task asks.

## Later

After the front page is the event.

### Desks follow the event

A desk should be the events about that desk. A bill whose headline never says "senate" should still be able to sit on the desk the event belongs to.

Desk groups, Trending, subtopics, and the topic half of search all use keywords in the title. For you with saved desks sorts those matches first. The edition is finite, so extra matches can stay off the home page. Onboarding already stores `topicIds`.

The cluster already keeps a lemma, an object, and places. That is the material for a desk. Keyword match can remain the fallback until a headline maps without it. The account session is enough to remember the desks. The open question is whether For you hides the other events or keeps them after the matches.

### A person stands behind a merge before a reader sees it

The event on the front page should be one the object rule assigned, or one a named reviewer accepted. A guest should not be able to approve, reject, merge, or split.

Strong matches publish with no reviewer. Weaker headlines wait on the management review queue. On the authored fixture, six of the nineteen headlines go to review. The queue has no session. The actor defaults to `local`. A wrong merge is the briefing a reader gets.

The account session already exists for readers. Review should use a named actor from that session and stay an editorial page. The fixture score does not say how often the open corpus will wait.

### The briefing is still there when this machine is off

A reader should be able to open yesterday's event without the operator's computer.

The database is a local H2 file. The canary is another local process, not a cloud stage. [ops/observability.md](ops/observability.md) says to add a tracer and an error tracker when a deploy target exists. Nothing in the repo names that target.

This waits on the grant question. Hosting retained headlines before a grant is the wrong order. Latest already opens the published event on this machine. A hosted copy would still publish headlines the terms do not allow.

### Clustering that holds past the fixture

Two bills should stay two events, and a bill that was passed and then signed should stay one event, on headlines the fixture did not author.

`hashing-v1` uses checked-in lists for names, places, and actions. Cosine is recorded and is not the cutoff. [cluster.md](cluster.md) already allows a stronger embedder under a new version when there is permitted text worth the cost. That replacement is not a summarizer, and it is not justified by the fixture score.

This waits on the review path above. A better assigner that nobody can split will publish the mistakes.

### Who serves meets the event only when it is that event

A holder should appear beside a briefing when that person is part of the same event. Otherwise the roster stays off the lead.

Who serves is a roster. It is not the briefing. A partial office roster must not say who controls a chamber.

This waits on a Congress.gov key and a complete roster before the page can describe a chamber.

### A market for the outcome of the event

A reader should be able to see a market for the outcome of the event they just read, then return to the outlets.

The market stays off the lead until the event and the market are the same question. It does not score outlets. A market shown beside a briefing needs a lawful venue, and it must not turn the reading into a tip sheet. Whether anything is shown before that venue exists is open.

### A daily note that opens the briefing

A reader should get a daily note of the events worth opening, shaped by the desks they saved. Each item still opens the briefing. The voice stays one event, read once.

Onboarding stores `topicIds`. For you reorders by those desks. The edition is finite, so extra matches can stay off the home page. The note uses that same list. It does not replace the story page. It does not chat instead of reading. It is not a reason to fetch text the grant does not allow.

Whether the note is the For you list or a separate surface is open. Whether For you hides events outside the saved desks stays open too.

## Non-goals

- A bias chart, a media-rating guide, or a fact checker. `/rating-system` explains how labels arrange coverage. Further screens for rating outlets or checking claims are out.
- Treating outlet lean as measured truth. The starter catalog and `lean` proposals arrange coverage. `not_a_measurement` stays true. Proposals do not write `dim_outlet`. Untracked stays off the bar.
- An article-framing score, a factuality score, or an ownership score. The rating page already says this edition does not score those, and does not assign a bias to a single article.
- Turning a summary into a fact checker, or into a claim that outlet lean is measured. Summaries are a requested product. They are composed for the reading from the text the grant allows. Today that text is the headline. A summary of the full article waits until a grant includes that text. They do not check an outlet's claims, and they do not treat the demo catalog as a measurement.
- Fetching excerpt, byline, or body the grant does not include. Clustered pages stay unfetched.
- Electron, or any desktop shell. This is a web app and a local API.
- A paid tier. The account page says the reading is free.
- Quoting the fixture's precision, recall, or purity as the behavior of the open web.

## Open questions

These change the order of the bets above.

1. May Latest show a headline before a written grant, or does that list stay on the operator's machine until the terms gap is closed? The corpus doc says a public response is not a grant. "Not yet" keeps Latest on this machine. A public list waits on a written grant.
2. Which text is the reading when the grant is only the headline: the attributed dek on home and the story page, the cluster overview still used by search, or one text every surface shares? They differ today. The answer decides what "read once" means for a clustered event.
3. Should For you hide briefings outside the saved desks, or keep showing them after the matches? Onboarding asks for three desks and then still shows the full list, reordered.
4. Which assignments publish with no reviewer, and which wait? The object rule publishes. The queue is unauthenticated. A wrong merge becomes the event a reader reads.
5. Is Who serves a reference page, or should a briefing name the person who holds the office in the headline? A partial roster cannot say who controls a chamber. An empty Congress.gov key skips the House and Senate refresh.
6. What is the first deploy target? The repo does not name one. Hosting the current Latest list would publish headlines before a written grant.
7. What text may a summary use? The grant is headline and image_url. Excerpt, byline, and body stay null, and clustered pages are not fetched. A summary starts from headlines. Summarizing the article waits until a grant includes that text.
8. May a market be shown beside a briefing before a lawful venue exists? The market has to be the same question as the event, and the reading must not become a tip sheet.
9. Is the daily note the For you list, or a separate assistant surface? Saved desks already shape For you. Whether that list hides other events is question 3. Either way, each item opens the briefing and does not fetch text the grant does not allow.
