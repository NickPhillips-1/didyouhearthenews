# Story detail

One story shows its title, the briefing, coverage after that reading, and the article track.

## Sub-features

- `story-title`: the page heading id `story-title` is the story title.
- `story-missing`: an unknown id shows an alert.
- `story-track`: sources sit in the region named "Sources" (the article track).
- `story-coverage`: "How it’s being covered" follows the opening briefing. Coverage groups are All, Left, Center, and Right.
- `story-more-like`: after the article, the page lists other briefings headed "More stories like this" when their titles share at least two content words. The block is absent when none do.

## How to get to it (user POV)

- From the front page, open a story link.
- Direct URL `/stories/:id`.
## Driving it with scripts/control-news-rater

Preconditions: `up`, `doctor ok`, and a story id that `GET /api/stories/:id` returns. A fresh database has none. Stop if it does not.

- Action: open the story. Command: `scripts/control-news-rater goto /stories/<id>`. Expect: `expect --text` of the title, `expect --text "How it’s being covered"`, radios All, Left, Center, and Right, a region named "Sources", and `aria` includes heading "story-title" text. The coverage radiogroup does not include Untracked.
- Action: screenshot the story. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/story-<id>.png`.

`story-missing`: `goto /stories/999999` expects an alert. That path does not prove a real story.

`story-more-like`: create two stories through the verification API whose titles share two content words, for example "Federal regulators shut Indiana bank" and "Federal regulators close another bank". Open the first. `expect --text` sees "More stories like this" after the briefing, plus the second title. A story with no such pair does not show that heading.

## Gotchas

- Creating the story through `POST /api/stories` waits on article fetch (about 8 seconds per URL) and needs network. A failed fetch still creates the story. Do not treat a timeout as a UI bug until the API response is in.
- The article track is not on the home page.
- Coverage comparison sits after the briefing. It is not the opening of the page.
