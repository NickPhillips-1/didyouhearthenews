# Management

`/management` is the administrator desk for Did you hear the news. It is outside the reader shell. An administrator sees Management in the reader sidebar. A guest and a reader do not. A fresh database has no stories, so every page below is the empty state.

The sidebar has two dropdowns. MANAGEMENT: Overview, Stories, Needs review, Political coverage, News sources. MONITORING: Algorithm performance, System health, Recent activity. Both start open. Each heading opens and closes its pages. Exactly one item is current. Needs review shows a count only when items are waiting. The connection pill shows one state at a time. Verify leaves management writes off, so the shell says "Read-only mode".

Old addresses still open: `/management?tab=overview` goes to Overview, `clustering` to Stories, `bias` to Political coverage, `sources` to News sources, `review` to Needs review, `logs` to Recent activity. `/review` goes to Needs review.

## Sub-features

- `management-overview`: a fresh database shows Overview, Website performance, the website metrics (Published stories, Published articles, Active news sources, Articles collected), "Everything is working normally.", and "More reviews are needed before we can measure accuracy." News processing and Recent activity are not on Overview.
- `management-nav`: one current item, the eight pages, and no count on Needs review.
- `management-live`: the connection pill shows one label. Pausing says article collection keeps running.
- `management-stories`: Stories says "No stories yet".
- `management-needs-review`: Needs review says "No articles are waiting for review."
- `management-coverage`: Political coverage says "No published stories yet".
- `management-news-sources`: News sources says "No news sources yet".
- `management-performance`: Algorithm performance shows Precision, Recall, F1 score, Clustering performance, Model drift, Evaluation results, Story size distribution, and Algorithm versions, and says "More reviews are needed before we can measure accuracy."
- `management-health`: System health lists Article collection, Article grouping, and Publishing, each "Waiting for data".
- `management-activity`: Recent activity says "Nothing has happened yet."

## How to get to it (user POV)

Sign up as `admin@example.test` with password `NewsRater123!` when a step opens the login page. After signup, open the path again. The shell says "Did you hear the news" and "Read-only mode".

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Verify lists `admin@example.test` and leaves management writes off. A fresh database has no stories.

### management-overview

- Action: open Overview signed out. Command: `scripts/control-news-rater goto /management/overview`. Expect: `expect --text "Log in"`.
- Action: sign up, then open Overview. Command: `goto /signup`, fill Email `admin@example.test`, fill Password `NewsRater123!`, click "Sign up", then `goto /management/overview`. Expect: `expect --text "Overview"` and `expect --text "See what's on the website and what needs your attention."` and `expect --text "Website performance"` and `expect --text "Published stories"` and `expect --text "Published articles"` and `expect --text "Active news sources"` and `expect --text "Articles collected"` and `expect --text "Everything is working normally."` and `expect --text "More reviews are needed before we can measure accuracy."` and `expect --text "Read-only mode"` and `expect --text "Did you hear the news"`. The main column does not include News processing or a Recent activity heading (the sidebar still does).
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-overview.png`.

### management-nav

- Action: read the sidebar on Overview. Expect: `expect --text "Stories"` and `expect --text "Needs review"` and `expect --text "Political coverage"` and `expect --text "News sources"` and `expect --text "Algorithm performance"` and `expect --text "System health"` and `expect --text "Recent activity"`. Command: `scripts/control-news-rater aria`. Expect buttons "Management" and "Monitoring", both expanded.
- Action: close Monitoring. Command: `click --name "Monitoring"`. Expect: `expect-absent --text "Algorithm performance"` and `expect-absent --text "System health"` and `expect --text "Stories"`.
- Action: open Monitoring again. Command: `click --name "Monitoring"`. Expect: `expect --text "Algorithm performance"` and `expect --text "System health"` and `expect --text "Recent activity"`.
- Action: confirm Needs review has no waiting count. The accessible name is "Needs review" with no items waiting. Command: `scripts/control-news-rater aria`. Expect the Needs review link without a number.
- Action: open Stories. Command: `click --name "Stories"`. Expect: `expect --text "See which articles have been grouped together"` and the address ends in `/management/stories`.
- Action: capture the sidebar. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-nav.png`.

### management-live

- Action: read the connection control in the sidebar. Expect one of "Connecting", "Live", "Trying to reconnect", "Offline", or "Paused", and not two of those at once.
- Action: pause updates. Command: `click --name "Pause updates"`. Expect: `expect --text "Paused"` and `expect --text "Article collection and publishing keep running."`.
- Action: capture the pill. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-live.png`.

### management-stories

- Action: open Stories. Command: `goto /management/stories`. Expect: `expect --text "Stories"` and `expect --text "No stories yet"` and `expect --text "Read-only mode"`.
- Action: capture the empty list. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-stories.png`.

### management-needs-review

- Action: open Needs review. Command: `goto /management/needs-review`. Expect: `expect --text "Needs review"` and `expect --text "No articles are waiting for review."`.
- Action: open today's pairs. Command: `goto /management/needs-review?category=daily`. Expect: `expect --text "There aren't enough grouped articles to review yet."`.
- Action: capture the empty queue. Command: `goto /management/needs-review` then `screenshot artifacts/verify/evidence/management-needs-review.png`.

### management-coverage

- Action: open Political coverage. Command: `goto /management/political-coverage`. Expect: `expect --text "Political coverage"` and `expect --text "No published stories yet"` and `expect --text "By article"`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-coverage.png`.

### management-news-sources

- Action: open News sources. Command: `goto /management/news-sources`. Expect: `expect --text "News sources"` and `expect --text "No news sources yet"`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-news-sources.png`.

### management-performance

- Action: open Algorithm performance. Command: `goto /management/algorithm-performance`. Expect: `expect --text "Algorithm performance"` and `expect --text "Model drift"` and `expect --text "Clustering performance"` and `expect --text "Evaluation results"` and `expect --text "Story size distribution"` and `expect --text "Not enough reviewed data."` and `expect --text "More reviews are needed before we can measure accuracy."` and `expect --text "Review articles"`. The page does not include News processing.
- Action: read algorithm versions on the same page. Expect: `expect --text "Algorithm versions"`. A fresh process may already have recorded the running version.
- Action: capture the page. Command: `goto /management/algorithm-performance` then `screenshot artifacts/verify/evidence/management-performance.png`.

### management-health

- Action: open System health. Command: `goto /management/system-health`. Expect: `expect --text "System health"` and `expect --text "Article collection"` and `expect --text "Article grouping"` and `expect --text "Publishing"` and `expect --text "Waiting for data"`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-health.png`.

### management-activity

- Action: open Recent activity. Command: `goto /management/recent-activity`. Expect: `expect --text "Recent activity"` and `expect --text "Nothing has happened yet."`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-activity.png`.

### Legacy addresses

- Action: open the old clustering tab. Command: `goto /management?tab=clustering`. Expect: `expect --text "No stories yet"`.
- Action: open the old review address. Command: `goto /review`. Expect: `expect --text "No articles are waiting for review."`.

## Gotchas

- Accuracy stays "More reviews are needed before we can measure accuracy." until a person has reviewed enough pairs. The page does not invent a percentage.
- Political leaning is a demo catalog. News sources says changing it is not available from this page.
- Read-only mode blocks changes to the website. "I'm not sure" on Needs review can still be saved.
- Pausing the connection pill does not stop article collection or publishing.
- Verify turns ingest and clustering off, so a fresh database stays empty. That is the expected state, not a failed precondition.
