# Search panel

Search opens over the shell. With an empty query it lists recent briefings under Trending. A title fragment narrows that list, and the row opens the briefing. The panel reads `GET /api/stories/index`, which has no coverage curve.

## Sub-features

- `search-panel-trending`: after a briefing exists, Search shows Trending and that title.
- `search-panel-match`: a title fragment keeps the briefing, and the row opens `/stories/:id`.

## How to get to it (user POV)

- Open the site root. The sidebar button is named "Search stories".
- The dialog is named "Search stories". The field is named "Search stories, topics and sources".
- An empty field headings the rows "Trending". A query headings them "Stories".
- A row is a link whose name includes the briefing title. It opens that briefing.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok` on a fresh database. Seed one briefing on the doctor API. This does not use port 8080.

- Action: create a briefing. Command: `curl -s -X POST "$API/api/stories" -H 'content-type: application/json' -d '{"title":"Ferry briefing opens","urls":["https://example.com/verify-search"]}'`. Expect: HTTP 201 and a JSON `id`. `$API` is the doctor line starting with `api`.
- Action: confirm the index is not a coverage payload. Command: `curl -s "$API/api/stories/index"`. Expect: the title "Ferry briefing opens", the key `outletNames`, and no key `distribution`.
- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "Did you hear the news"`.
- Action: open search. Command: `scripts/control-news-rater click --name "Search stories"`. Expect: `expect --text "Trending"` and `expect --text "Ferry briefing opens"`.
- Action: capture Trending. Command: `aria` saved to `artifacts/verify/evidence/search-panel-trending-aria.txt` and `screenshot artifacts/verify/evidence/search-panel-trending.png`.
- Action: type a title fragment. Command: `fill --name "Search stories, topics and sources" --text "Ferry"`. Expect: `expect --text "Stories"` and `expect --text "Ferry briefing opens"`.
- Action: capture the match. Command: `screenshot artifacts/verify/evidence/search-panel-match.png`.
- Action: open the row. Command: `click --name "Ferry briefing opens 1 source"`. Expect: `expect-absent --text "Search stories, topics and sources"` and `expect --text "Ferry briefing opens"`.
- Action: capture the opened briefing. Command: `screenshot artifacts/verify/evidence/search-panel-opened.png`.

## Gotchas

- The sidebar control is "Search stories". The tab labeled "Search" is hidden at the 1280 viewport.
- `example.com` is a real fetch during create. The index itself does not fetch pages. If create never returns, read `artifacts/verify/instance/backend.log`.
- A lead photo can open the first-visit dialog on `/` before search. "I'm not interested" closes it. Search is a dialog on top of home, so dismiss the welcome dialog first when it is present.
- Topic labels match from two characters. "Ferry" is not a desk name, so the list under the query is the briefing.
- `click --name "Ferry briefing opens"` hits the lead link first. The search overlay intercepts that click. The row's accessible name includes the source count, so use `Ferry briefing opens 1 source`.
