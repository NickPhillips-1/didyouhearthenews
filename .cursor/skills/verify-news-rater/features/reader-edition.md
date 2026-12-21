# Reader edition

The front page opens on the event. The story page keeps coverage after that briefing. A fresh database can prove the empty home. Populated steps need stories and ingest rows.

## Sub-features

- `reader-edition-empty`: a fresh database shows "No stories yet" and the brand "Did you hear the news". Daily Briefing stays off that empty page.
- `reader-edition-lead`: the lead headline comes before the photo. The publication count is distinct names, not article volume.
- `reader-edition-briefing`: on For you, Daily Briefing sits to the left of the top story. Top News Stories sits directly below that card, in the same column width, and lists at most five stories. Each title on the card or in the list opens that briefing.
- `reader-edition-latest`: a Latest row keeps its photo beside the headline when a real photo exists.
- `reader-edition-story`: the story page lists numbered sources. "How it’s being covered" follows the briefing.

## How to get to it (user POV)

- Open the site root.
- The header brand "Did you hear the news" is always on that page.
- The lead link is named "Lead story: " plus the title.
- Daily Briefing sits to the left of the top story when the front page has a pictured lead. Top News Stories sits directly below Daily Briefing, in the same column width.
- Latest News Stories sits under the topic sections.
- A story opens on the headline. Sources and coverage comparison follow.

## Driving it with scripts/control-news-rater

The harness is not an automated markdown runner. Feature id `reader-edition`.

Preconditions: `up` and `doctor ok`. Fresh data has no stories.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `scripts/control-news-rater expect --text "No stories yet"` and `expect --text "Did you hear the news"`.
- Action: read the accessible tree. Command: `scripts/control-news-rater aria`. Expect: a status whose name includes "No stories yet" and a link "Did you hear the news".
- Action: capture the empty front page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/reader-edition-empty.png`. Expect: the file exists after `down`. `text` does not include "Daily Briefing".

`reader-edition-lead`, `reader-edition-briefing`, `reader-edition-latest`, and `reader-edition-story` are unmet on a fresh verify database. Do not seed through a hidden endpoint. When stories exist:

- Briefing: `text` includes "Daily Briefing" and "Top News Stories". The Daily Briefing region is left of the top story on a wide canvas. Top News Stories follows Daily Briefing in that same column and lists at most five stories. A title on the card or in the list opens `/stories/:id`. Capture `artifacts/verify/evidence/reader-edition-briefing.png`.

- Lead: `aria` includes "Lead story:". The headline is above the photo in the page order. A publication count uses "publication" or "publications" when `reading.publicationCount` is greater than 0. Do not treat `articleCount` as that count.
- Latest: when a feed row has a real photo, that photo sits beside the headline. Capture `artifacts/verify/evidence/reader-edition-home.png`.
- Story: open the lead. Expect "STORY BRIEFING", the title, numbered sources under "Sources and evidence", and "How it’s being covered" after the opening. Capture `artifacts/verify/evidence/reader-edition-story.png`.

## Gotchas

- Empty home is not a pass for the lead photo, Latest photo, or story sources.
- The operator's app on port 4200 is a different database. Doctor must show a verification URL and a data directory under `artifacts/verify/instance`.
- Do not invent a create form. `POST /api/stories` is API-only, and this feature does not seed.
