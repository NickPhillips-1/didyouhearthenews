# Daily feed

Latest sits under the pasted stories. It lists articles from the last day, or says that none are in that window.

## Sub-features

- `daily-feed-empty`: a fresh verify database shows region Latest, the empty copy "No articles in the last day.", and the home status "No stories yet". No requirement that NASA answer.
- `daily-feed-items`: the Latest region lists a headline that opens an in-app story, with publisher and, when present, time, and that outlet's coverage bar under the headline. When the opened briefing or the feed has a real photo, that photo sits beside the headline. Unmet on a fresh verify database.

## How to get to it (user POV)

- Open the site root.
- The header brand "Did you hear the news" is always on that page.
- Region Latest is under the pasted stories, including when the page says "No stories yet".
- Its empty copy is "No articles in the last day."

## Driving it with scripts/control-news-rater

The harness is not an automated markdown runner. Feature id `daily-feed`.

Preconditions: `up` and `doctor ok`. A fresh verify database has no stories and no ingest rows.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: region Latest is present. `scripts/control-news-rater expect --text "No articles in the last day."`, `expect --text "No stories yet"`, and `expect --text "Did you hear the news"`.
- Action: read the accessible tree. Command: `scripts/control-news-rater aria`. Expect: a region named Latest, and a status whose name includes "No stories yet".
- Action: capture the empty front page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/daily-feed-empty.png`. Expect: the file exists after `down`.

`daily-feed-items` is unmet on a fresh verify database. Do not seed through a hidden endpoint. Populated ingest rows are a precondition. When met, the Latest region lists a headline that opens an in-app story, with publisher and, when present, time, and that outlet's coverage bar under the headline. A headline that is an approved member of a published clustered story opens that briefing. A headline waiting on review stays in the list and is not a link. A real briefing photo, or the feed photo when the briefing has none, sits beside the headline. A share default does not.

## Gotchas

- `scripts/control-news-rater` cannot read `target` or `rel`. Those are covered by the home component spec, not this feature.
- "No articles in the last day." is a different string from "No stories yet". `daily-feed-empty` expects both.
- Green CI is not a substitute for this run.
- The operator's app on port 4200 is a different database. Doctor must show a verification URL and a data directory under `artifacts/verify/instance`.
