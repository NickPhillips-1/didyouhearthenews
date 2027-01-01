# Story detail

One story shows its title and the All, Left, Center, and Right coverage groups above the photo, then the article track. The photo has no credit line and no briefing list under it. Publication count, percents, and Untracked sit in Coverage breakdown.

## Sub-features

- `story-title`: the page heading id `story-title` is the story title.
- `story-missing`: an unknown id shows an alert.
- `story-track`: sources sit in the region named "Sources" (the article track).
- `story-coverage`: All, Left, Center, and Right sit above the photo, after the headline. The heading "How it’s being covered" stays off the page.
- `story-similar-topics`: under Coverage breakdown, the page lists Similar News Topics for the desk that matches the story title. On a wide canvas that block sits on the right. A mortgage-rate headline shows Economy. The other landing desks stay off that block. The block is absent when no desk matches.
- `story-more-like`: under Coverage breakdown, the page lists other briefings headed "More stories like this" when their titles share at least two content words. On a wide canvas that block sits on the right. The block is absent when none do.

## How to get to it (user POV)

- From the front page, open a story link.
- Direct URL `/stories/:id`.
## Driving it with scripts/control-news-rater

Preconditions: `up`, `doctor ok`, and a story id that `GET /api/stories/:id` returns. A fresh database has none. Stop if it does not.

- Action: open the story. Command: `scripts/control-news-rater goto /stories/<id>`. Expect: `expect --text` of the title, radios All, Left, Center, and Right, a region named "Sources", and `aria` includes heading "story-title" text. `expect-absent --text "How it’s being covered"`. The coverage radiogroup does not include Untracked. The opening has no coverage chip row. Publication count and Untracked appear in Coverage breakdown. The opening has no dek under the title. When the story has a photo, the All, Left, Center, and Right groups appear above that image, after the headline. The photo has no "Image from" credit and no briefing list under it.
- Action: screenshot the story. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/story-<id>.png`.

`story-missing`: `goto /stories/999999` expects an alert. That path does not prove a real story.

`story-similar-topics`: create a story through the verification API whose title matches a desk, for example "Mortgage rates stuck above 7 percent". Open it. `expect --text` sees "Similar News Topics". The Similar News Topics block sits under Coverage breakdown and names Economy. Technology, Business, Politics, and Media stay off that block. On a wide canvas the block is on the right. A story whose title matches no desk does not show that heading.

`story-more-like`: create two stories through the verification API whose titles share two content words, for example "Federal regulators shut Indiana bank" and "Federal regulators close another bank". Open the first. `expect --text` sees "More stories like this" under Coverage breakdown, plus the second title. On a wide canvas the block is on the right. A story with no such pair does not show that heading.

## Gotchas

- Creating the story through `POST /api/stories` waits on article fetch (about 8 seconds per URL) and needs network. A failed fetch still creates the story. Do not treat a timeout as a UI bug until the API response is in.
- The article track is not on the home page.
- Coverage comparison sits above the photo, after the headline.
- The story photo has no caption and no briefing bullets under it. Home photos keep their credits.
