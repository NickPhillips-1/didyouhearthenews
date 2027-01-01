# U.S. national politics corpus

Ingest stays on the existing star. This catalog is U.S. national straight news. Local Docker loads these stored feeds from `application-local.properties` beside the technology, economy, business, and media desks. A national desk with a stored document is approved so the same event can cluster across outlets. Associated Press, Reuters, the Wall Street Journal, USA Today, and National Review stay unapproved because no document was stored. There is no article-framing model and no full-text fetch. Headline clustering is the job in [cluster.md](cluster.md). It does not publish while `approved` is false. A public RSS response is not a grant.

`section-feed` is on for a politics desk, so a headline from that desk is kept when it does not use the signal list. A general feed, a US-news feed, the Los Angeles Times politics feed, and the New York Times politics feed stay on the signal list. `permitted-fields` is `headline` and `image_url`. Excerpt, byline, and body stay null. `grant-expires-at` is unset, so raw payloads are not retained. `politics-scope` is on where an endpoint was stored for this corpus. A miss is dropped before validation. The log line is `ingest.scope.drop`. The item is not stored and it is not a `REJECT`. Opinion paths, the path denylist (including Axios city desks under `/local/`), and sports words still apply. CNN also requires a `politics` path segment.

A signal is one of `politics`, `congress`, `senate`, `white house`, `election`, `elections`, `supreme court`, `scotus`, `immigration`, `deportation`, `justice department`, `pentagon`, or `homeland security`, matched as a whole word or a hyphen-normalized slug phrase. Bare `president`, `party`, `court`, and `us` are not signals. `/us-news` is not a signal.

Latest lists a headline from the last 24 hours only when that publisher has a current source with `approved` and `enabled` set. The corpus row stays either way. Latest draws that outlet's coverage bar under the headline. One catalog or proposal lean fills the bar. A domain with neither stays untracked. Story cards still draw the briefing bar. `FeedStoryOpener` does not call `StoryService.openHeadline`, so a new headline is not fetched and does not become a briefing. Choosing a Latest headline opens the clustered briefing when that headline is an approved member of the published event. A headline waiting on review stays in the list and does not open the candidate event. Any other headline, including one still on review, opens the briefing with that title, or creates one through story create. Paste-a-story is unchanged. A Latest photo is the opened briefing picture when that URL has one, otherwise the feed image on the ingest fact. A share default is not shown.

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

Each row in this table is approved. Each stored feed keeps the headline and the feed image URL, and `politics-scope` is on. An endpoint is stored only where the GET returned a document. Feeds checked again on 2026-12-12 still returned a document. `section-feed` is on for Fox News, the Washington Post, Politico, The Hill, CBS News, NBC News, the Washington Examiner, and the New York Post. It stays off for NPR, ProPublica, the New York Times, Axios, and The Guardian US.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| NPR | RSS, topic 1014. Signal gate. The sample included an encryption item, so this is not a section feed. | `https://feeds.npr.org/1014/rss.xml` | 200 | Personal or non-news 501(c)(3) use only. Needs written permission from the NPR Permissions Coordinator. |
| Fox News | RSS politics. `section-feed` is on. | `https://feeds.foxnews.com/foxnews/politics` | 200 | Public politics RSS. Needs a grant that covers retaining and showing headlines. |
| New York Times | RSS `Politics.xml`. The sample included a non-politics item, so `section-feed` stays off. | `https://rss.nytimes.com/services/xml/rss/nyt/Politics.xml` | 200 | Personal, non-commercial use. Needs written permission before this product retains headlines. |
| CNN | News sitemap. Requires a `politics` path segment. Drops `/cnn-underscored/`. | `https://www.cnn.com/sitemap/news.xml` | 200 | CNN no longer publishes an RSS feed. Needs a grant that covers retaining and showing headlines. |
| ProPublica | Main RSS. An article is kept only when the headline or slug has a signal. The feed as a whole is not in scope. | `https://www.propublica.org/feeds/propublica/main` | 200 | Personal RSS use only. Automatic republication is forbidden. |
| The Washington Post | RSS politics. Full text stays out of bounds. | `https://feeds.washingtonpost.com/rss/politics` | 200 | Needs a grant that covers retaining and showing headlines. A public response is not a grant. |
| Axios | Main feed. This is the general feed, not a politics section. Politics URLs were not stored. Full text stays out of bounds. | `https://api.axios.com/feed/` | 200 on this URL. Politics URLs returned 404 or 403. | Needs a grant before approval. |
| Politico | RSS politics. `section-feed` is on. | `https://rss.politico.com/politics-news.xml` | 200 | Needs a grant that covers retaining and showing headlines. |
| The Hill | RSS home news. `section-feed` is on. | `https://thehill.com/homenews/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |
| CBS News | RSS politics. `/rss/politics` was not stored. `section-feed` is on. | `https://www.cbsnews.com/latest/rss/politics` | 200. `/rss/politics` returned 404. | Needs a grant that covers retaining and showing headlines. |
| NBC News | RSS politics. `section-feed` is on. | `https://feeds.nbcnews.com/nbcnews/public/politics` | 200 | Needs a grant that covers retaining and showing headlines. |
| The Guardian US | RSS `us-news`. This is not a politics section feed. | `https://www.theguardian.com/us-news/rss` | 200 | Needs a grant that covers retaining and showing headlines. |
| Washington Examiner | RSS politics. `section-feed` is on. | `https://www.washingtonexaminer.com/politics/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |
| New York Post | RSS politics. `section-feed` is on. Paths are `/us-news/`. | `https://nypost.com/politics/feed/` | 200 | Needs a grant that covers retaining and showing headlines. |
| BBC News | RSS, US and Canada. Not a politics section, so the signal list still applies. | `https://feeds.bbci.co.uk/news/world/us_and_canada/rss.xml` | 200 on 2026-12-12 | A public feed is not a grant. |
| ABC News | RSS politics. Sports words still drop NBA items mixed into the document. `section-feed` is on. | `https://abcnews.go.com/abcnews/politicsheadlines` | 200 on 2026-12-12 | The domain stays `abcnews.go.com`, not `go.com`. |

## No endpoint

These sources are `approved=false`. Excerpt, byline, and body stay null. `politics-scope` is off. No endpoint is stored.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| Associated Press | No fetch. A customer agreement is required before any fetch. | No | 403. A license is required. | A public page is not a grant. |
| Reuters | No fetch. A customer agreement is required before any fetch. | No | 404 | The public RSS URL returned 404. |
| The Wall Street Journal | No fetch. Full text stays out of bounds. | No | Politics URLs returned 403, 401, or 404. A business RSS returned 200 and was not stored. | The business document is a markets roundup, not this corpus. |
| USA Today | No fetch. | No | 402 | The Washington RSS URL returned 402. |
| National Review | No fetch. It is an opinion publication. | No | 200, and the publication is opinion. | A public feed is not a grant. |

## Endpoints kept, outside this scope

NASA, PublicSource, WESA, and The Conversation keep their previous endpoints and stay approved, because those rows were already enabled in the operator database. `politics-scope` is off. This pass did not replace those URLs and did not record a new HTTP status for them.

| Publication | Method | Endpoint stored | HTTP | Terms gap |
| --- | --- | --- | --- | --- |
| NASA | RSS news releases. | `https://www.nasa.gov/news-release/feed/` | Not rechecked for this corpus. | Approval still needs a NASA page or written confirmation that covers retaining and showing news-release titles. The brand page is not that grant. |
| PublicSource | RSS. | `https://www.publicsource.org/feed/` | Not rechecked for this corpus. | No wholesale or automatic republication. |
| WESA | RSS. | `https://www.wesanews.org/index.rss` | Not rechecked for this corpus. | The 2013 PDF is not a readable grant. |
| The Conversation | Atom, U.S. articles. | `https://theconversation.com/us/articles.atom` | Not rechecked for this corpus. | No systematic republication, and the engine does not send their page counter. |

## Limits

- Latest hides a publisher that has no current approved and enabled source. A national desk with a stored document is approved. The corpus row stays either way. On 2026-11-30 a read-only copy of the operator database had 270 public stories. Those briefings stay until someone runs the confirmed reset. This change does not delete them.
- On a politics desk, `section-feed` keeps a headline that never uses a listed signal, such as a funding bill whose path is not `/politics/`. The signal list still applies to a general feed. It misses diplomacy that names only a foreign leader. It can keep a local story filed under `/politics/`.
- Associated Press, Reuters, the Wall Street Journal, and USA Today still have no stored document. National Review stays unfetched because it is an opinion publication.
- Showing a headline still needs a grant. A public RSS response is not that grant.
- Publisher lean and article framing stay different things, and only the first exists. Lean is not a measure of accuracy. A domain with no catalog row stays `UNTRACKED`. There is no article-framing model, and `ml/lean` is not wired into the fetch.
- The reset deletes the local reader star and the corpus, including pasted stories, because those rows are also `MANUAL`. Confirmation, the file-URL guards, and the H2 script backup are the controls. There is no cloud database to point it at.

## Added 2026-12-12

These desks were added because each GET returned a document. Headline and image only.

| Publication | Method | Endpoint stored | HTTP | Section feed |
| --- | --- | --- | --- | --- |
| PBS NewsHour | RSS politics. | `https://www.pbs.org/newshour/feeds/rss/politics` | 200 | On |
| HuffPost | RSS politics. Paths are `/entry/`. | `https://www.huffpost.com/section/politics/feed` | 200 | On |
| Vox | Atom politics. | `https://www.vox.com/rss/politics/index.xml` | 200 | On |
| TIME | RSS politics. Paths are `/article/`. | `https://time.com/politics/feed/` | 200 | On |
| Breitbart | RSS politics. | `https://www.breitbart.com/politics/feed/` | 200 | On |
| The Washington Times | RSS politics. Paths omit `/politics/`. | `https://www.washingtontimes.com/rss/headlines/news/politics/` | 200 | On |
| Roll Call | RSS. | `https://rollcall.com/feed/` | 200 | On |
| NewsNation | RSS politics. Some items use `/us-news/`. | `https://www.newsnationnow.com/politics/feed/` | 200 | On |
| The Atlantic | Atom politics. | `https://www.theatlantic.com/feed/channel/politics/` | 200 | On |
| CNBC | Atom politics and policy. | `https://www.cnbc.com/id/10000113/device/rss/rss.html` | 200 | On |
| The Daily Wire | RSS news. Paths are `/news/`. | `https://www.dailywire.com/feeds/rss.xml` | 200 | On |
| Mother Jones | RSS politics. | `https://www.motherjones.com/politics/feed/` | 200 | On |
| Slate | RSS news and politics. | `https://slate.com/feeds/news-and-politics.rss` | 200 | On |
| Los Angeles Times | RSS politics. `/california/` stays out. | `https://www.latimes.com/politics/rss2.0.xml` | 200 | Off |
| Al Jazeera | World RSS. Not a politics section. | `https://www.aljazeera.com/xml/rss/all.xml` | 200 | Off |
| The Daily Beast | Latest RSS. Not a politics section. | `https://www.thedailybeast.com/arc/outboundfeeds/rss/?outputType=xml` | 200 | Off |

News sitemaps added the same day, with `section-feed` on, because each RSS window is only the latest items. Opinion paths, the path denylist, and sports words still drop. Counts are `<loc>` entries in the document.

| Publication | Endpoint stored | URLs in the document |
| --- | --- | --- |
| New York Times | `https://www.nytimes.com/sitemaps/new/news.xml.gz` | 563 |
| Fox News | `https://www.foxnews.com/sitemap.xml?type=news` | 249 |
| New York Post | `https://nypost.com/news-sitemap.xml` | 485 |
| The Hill | `https://thehill.com/news-sitemap.xml` | 124 |
| Axios | `https://www.axios.com/sitemaps/news.xml` | 139 |
| Washington Examiner | `https://www.washingtonexaminer.com/news-sitemap.xml` | 120 |
| NBC News | `https://www.nbcnews.com/sitemap/nbcnews/sitemap-news` | 87 |
| TIME | `https://time.com/news-sitemap.xml` | 75 |
| CNBC | `https://www.cnbc.com/sitemap_news.xml` | 93 |
