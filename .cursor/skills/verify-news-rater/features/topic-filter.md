# Topic filter

Sidebar desks filter the front page by query `topic` and `subtopic`.

## Sub-features

- `topic-chip`: choosing a desk sets `?topic=` and marks that control pressed. Sidebar "Technology" sets `?topic=technology`.
- `topic-subtopic`: a subtopic adds `subtopic`. Search can open a subtopic. The current shell has no hover panel.
- `topic-empty-match`: when stories exist and none match, the page says "No stories match" plus the topic label.

## How to get to it (user POV)

- On the front page, a guest sees the sidebar section labeled "Topics". A signed-in reader sees "Following".
- Guest Topics lists Technology, Economy, Business, Politics, and Media. Sidebar "Technology" goes to `/?topic=technology`.
- "For you" is the default and does not put `topic` in the URL.
- The edition is finite. A matching story past the cap can stay off the page.

## Driving it with scripts/control-news-rater

Preconditions: `up`, `doctor ok`, and at least one story whose title does not match the topic under test. A fresh database does not meet this. Stop and name the missing story.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: the Topics navigation is in `aria`.
- Action: choose Technology. Command: `scripts/control-news-rater click --name "Technology"`. Expect: `goto` is unnecessary; `text` includes "Technology" and the address bar path is `/?topic=technology`. Read the URL with `aria` only if the copy is not enough; a pressed desk is in `aria`.
- Action: screenshot. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/topic-technology.png`.

## Gotchas

- With zero stories the template shows "No stories yet" and never "No stories match". That is not a topic-filter pass.
- Guest sidebar Topics lists Technology, Economy, Business, Politics, and Media. `click` uses the first button or link with that name.
- There is no subtopic hover panel on the current shell. If a subtopic step cannot find the name, open it from search or `goto /?topic=technology&subtopic=artificial-intelligence` and report a click miss. Do not click by coordinates.
