# U.S. national politics corpus

Ingest stays on the existing star. This catalog narrows it to U.S. national straight news. The ten sources already enabled in the operator database stay approved. Every other source stays unapproved. There is no article-framing model and no full-text fetch. Headline clustering is the job in [cluster.md](cluster.md). It does not publish while `approved` is false. A public RSS response is not a grant.

`section-feed` is off on every source. A feed name is not a sample. `permitted-fields` is `headline` and `image_url`. Excerpt, byline, and body stay null. `grant-expires-at` is unset, so raw payloads are not retained. `politics-scope` is on only where an endpoint was stored for this corpus. A miss is dropped before validation. The log line is `ingest.scope.drop`. The item is not stored and it is not a `REJECT`. Opinion paths, the path denylist, and sports words still apply. CNN also requires a `politics` path segment.

A signal is one of `politics`, `congress`, `senate`, `white house`, `election`, `elections`, `supreme court`, `scotus`, `immigration`, `deportation`, `justice department`, `pentagon`, or `homeland security`, matched as a whole word or a hyphen-normalized slug phrase. Bare `president`, `party`, `court`, and `us` are not signals. `/us-news` is not a signal.

Latest lists a headline from the last 24 hours only when that publisher has a current source with `approved` and `enabled` set. The corpus row stays either way. Latest draws that outlet's coverage bar under the headline. One catalog or proposal lean fills the bar. A domain with neither stays untracked. Story cards still draw the briefing bar. `FeedStoryOpener` does not call `StoryService.openHeadline`, so a new headline is not fetched and does not become a briefing. Choosing a Latest headline opens the briefing with that title, or creates one through story create. Paste-a-story is unchanged. A Latest photo is the opened briefing picture when that URL has one, otherwise the feed image on the ingest fact. A share default is not shown.

The HTTP results below are from 2026-11-30. The engine's fetch client sends `User-Agent: DidYouHearTheNews/1.0`.

## Reset

Run from `backend/`. The command does not start Spring and does not start the scheduler. The default is a dry-run. It prints the JDBC URL and counts for public articles and stories, ingest article dimensions and facts, bridges, observations, audits, runs, raw payloads, and lean samples, sample articles, reviews, adjudications, and proposals. It deletes nothing.

```bash
mvn -q exec:java -Dexec.mainClass=com.newsrater.ingest.NewsDataReset
```

The default URL is `jdbc:h2:file:./data/newsrater;IFEXISTS=TRUE`. A URL that is not `jdbc:h2:file:` is refused. `AUTO_SERVER` is refused, because that setting would attach to a live backend. `IFEXISTS=TRUE` is required, because a dry-run without it creates a new database file. Stop the backend before a confirmed run.

`--execute` without `--confirm RESET-NEWS-DATA` prints the dry-run and exits non-zero. A confirmed execute writes `./data/backups/newsrater-<timestamp>.sql` first. If that backup fails, nothing is deleted.

```bash
mvn -q exec:java -Dexec.mainClass=com.newsrater.ingest.NewsDataReset -Dexec.args='--execute --confirm RESET-NEWS-DATA'
```

The delete removes cluster membership, briefings, audits, postings, features, runs, and events, then public `fact_article` and `dim_story`, then ingest observations, audits, bridges, facts, article dimensions, and raw payloads. It sets `ops_source_lease.run_key`, `holder`, and `lease_until` to null, and checkpoint `run_key`, `etag`, `last_modified`, and `archive_url` to null, and only then deletes `fact_ingestion_run`. The lease row stays. Acquire only updates an existing lease. Then it deletes lean proposals, adjudications, reviews, sample articles, and samples.

It keeps `dim_outlet`, `dim_date`, ingest publishers, domains, sources, and permissions, the schemas, and application settings. It does not drop a schema or delete the database file. Pasted stories go with the reader star, because those rows are also `MANUAL`.

## Stored feeds

NPR, ProPublica, Fox News, the New York Times, and CNN are approved because those rows were already enabled in the operator database. The other rows in this table stay `approved=false`. Each stored feed keeps the headline and the feed image URL, and `politics-scope` is on. An endpoint is stored only where the GET returned a document.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| NPR | RSS, topic 1014. Signal gate. The sample included an encryption item, so this is not a section feed. | `https://feeds.npr.org/1014/rss.xml` | 200 | Personal or non-news 501(c)(3) use only. Needs written permission from the NPR Permissions Coordinator. |
| Fox News | RSS politics. Signal gate. | `https://feeds.foxnews.com/foxnews/politics` | 200 | Public politics RSS. Needs a grant that covers retaining and showing headlines. |
| New York Times | RSS `Politics.xml`. The sample included a non-politics item, so `section-feed` stays off. | `https://rss.nytimes.com/services/xml/rss/nyt/Politics.xml` | 200 | Personal, non-commercial use. Needs written permission before this product retains headlines. |
| CNN | News sitemap. Requires a `politics` path segment. Drops `/cnn-underscored/`. | `https://www.cnn.com/sitemap/news.xml` | 200 | CNN no longer publishes an RSS feed. Needs a grant that covers retaining and showing headlines. |
| ProPublica | Main RSS. An article is kept only when the headline or slug has a signal. The feed as a whole is not in scope. | `https://www.propublica.org/feeds/propublica/main` | 200 | Personal RSS use only. Automatic republication is forbidden. |
| The Washington Post | RSS politics. Full text stays out of bounds. | `https://feeds.washingtonpost.com/rss/politics` | 200 | Needs a grant that covers retaining and showing headlines. A public response is not a grant. |
| Axios | Main feed. This is the general feed, not a politics section. Politics URLs were not stored. Full text stays out of bounds. | `https://api.axios.com/feed/` | 200 on this URL. Politics URLs returned 404 or 403. | Needs a grant before approval. |
| Politico | RSS. `section-feed` stays off because the feed name is not a sample. | `https://rss.politico.com/politics-news.xml` | 200 | Needs a grant that covers retaining and showing headlines. |
| The Hill | RSS home news. `section-feed` stays off. | `https://thehill.com/homenews/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |
| CBS News | RSS politics. `/rss/politics` was not stored. `section-feed` stays off. | `https://www.cbsnews.com/latest/rss/politics` | 200. `/rss/politics` returned 404. | Needs a grant that covers retaining and showing headlines. |
| NBC News | RSS politics. `section-feed` stays off. | `https://feeds.nbcnews.com/nbcnews/public/politics` | 200 | Needs a grant that covers retaining and showing headlines. |
| The Guardian US | RSS `us-news`. This is not a politics section feed. | `https://www.theguardian.com/us-news/rss` | 200 | Needs a grant that covers retaining and showing headlines. |
| Washington Examiner | RSS politics. `section-feed` stays off because the feed name is not a sample. | `https://www.washingtonexaminer.com/politics/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |
| New York Post | RSS politics. `section-feed` stays off. | `https://nypost.com/politics/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |

## No endpoint

These sources are `approved=false`. Excerpt, byline, and body stay null. `politics-scope` is off. No endpoint is stored.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| Associated Press | No fetch. A customer agreement is required before any fetch. | No | 403. A license is required. | A public page is not a grant. |
| Reuters | No fetch. A customer agreement is required before any fetch. | No | 404 | The public RSS URL returned 404. |
| BBC News | No fetch. The public politics feed is UK news, so it is not a section feed. | No | 200, and the document is UK news. | A public feed is not a grant. |
| The Wall Street Journal | No fetch. Full text stays out of bounds. | No | Politics URLs returned 403, 401, or 404. A business RSS returned 200 and was not stored. | The business document is a markets roundup, not this corpus. |
| USA Today | No fetch. | No | 402 | The Washington RSS URL returned 402. |
| ABC News | No fetch. `politicsheadlines` returned an AP sports wire. | No | 200, and the document is an AP sports wire. | The domain stays `abcnews.go.com`, not `go.com`. |
| National Review | No fetch. It is an opinion publication. | No | 200, and the publication is opinion. | A public feed is not a grant. |

## Endpoints kept, outside this scope

NASA, PublicSource, Spotlight PA, WESA, and The Conversation keep their previous endpoints and stay approved, because those rows were already enabled in the operator database. `politics-scope` is off. This pass did not replace those URLs and did not record a new HTTP status for them.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| NASA | RSS news releases. | `https://www.nasa.gov/news-release/feed/` | Not rechecked for this corpus. | Approval still needs a NASA page or written confirmation that covers retaining and showing news-release titles. The brand page is not that grant. |
| PublicSource | RSS. | `https://www.publicsource.org/feed/` | Not rechecked for this corpus. | No wholesale or automatic republication. |
| Spotlight PA | RSS. | `https://www.spotlightpa.org/feeds/full.xml` | Not rechecked for this corpus. | Terms forbid robots and offline readers. Needs a signed partner agreement. |
| WESA | RSS. | `https://www.wesanews.org/index.rss` | Not rechecked for this corpus. | The 2013 PDF is not a readable grant. |
| The Conversation | Atom, U.S. articles. | `https://theconversation.com/us/articles.atom` | Not rechecked for this corpus. | No systematic republication, and the engine does not send their page counter. |

## Limits

- Latest hides a publisher that has no current approved and enabled source. The ten sources already enabled in the operator database stay approved. The corpus row stays either way. On 2026-11-30 a read-only copy of the operator database had 270 public stories. Those briefings stay until someone runs the confirmed reset. This change does not delete them.
- The scope gate misses diplomacy that names only a foreign leader, and it misses a bill that never uses a listed signal. It can keep a local story filed under `/politics/`.
- Several candidates have no permitted feed. The enabled set will not be 20 to 30 publications.
- Showing a headline still needs a grant. A public RSS response is not that grant.
- Publisher lean and article framing stay different things, and only the first exists. Lean is not a measure of accuracy. A domain with no catalog row stays `UNTRACKED`. There is no article-framing model, and `ml/lean` is not wired into the fetch.
- The reset deletes the local reader star and the corpus, including pasted stories, because those rows are also `MANUAL`. Confirmation, the file-URL guards, and the H2 script backup are the controls. There is no cloud database to point it at.
