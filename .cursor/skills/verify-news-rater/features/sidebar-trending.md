# Sidebar trending

Trending lists desks ranked from stories already in the catalog. A guest can open a desk or go to signup. A signed-in reader can follow from Trending and unfollow from Following.

## Sub-features

- `sidebar-trending-empty`: a fresh database has no Trending section.
- `sidebar-trending-guest`: a Climate story puts Climate under Trending for a guest.
- `sidebar-trending-follow`: Follow Climate in Trending moves that desk under Following.
- `sidebar-trending-unfollow`: Unfollow Climate returns it to Trending.

## How to get to it (user POV)

- Open the site root. The sidebar is labeled Sections.
- With no stories, Following or Topics is present and Trending is not.
- After a Climate story exists, Trending lists Climate. The desk name opens `?topic=climate`.
- The plus on that row is named Follow Climate in Trending. Home's Follow Climate is a different control.
- A signed-in reader with Climate followed sees it under Following. The check is Unfollow Climate.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok` on a fresh database. A fresh database cannot prove Trending until a story exists. Seed via `POST /api/stories` the same way as [create-story-api.md](create-story-api.md). This email must not already exist.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "No stories yet"` and `expect-absent --text "Trending"`.
- Action: capture the empty rail. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-empty-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-empty.png`.
- Action: create a Climate story on the doctor API. Command: `curl -s -X POST "$API/api/stories" -H 'content-type: application/json' -d '{"title":"Climate talks open","urls":["https://example.com/verify"]}'`. Expect: HTTP 201 and a JSON `id`. `$API` is the doctor line starting with `api`.
- Action: reload home. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "Trending"` and `expect --text "Climate"`.
- Action: capture guest Trending. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-guest-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-guest.png`.
- Action: open the Climate desk in the rail. Command: `click --name "Climate"`. Expect: the URL includes `topic=climate`.
- Action: sign up. Command: `goto /signup`, `fill --name "Email" --text "reader.sidebar-trending@example.test"`, `fill --name "Password" --text "NewsRater123!"`, `click --name "Sign up"`. Expect: `expect --text "Choose at least 3 desks"`.
- Action: skip desks so Climate is not in `topicIds`. Command: `click --name "Skip for now"`. Expect: `expect --text "Your front page is ready"`. Then `click --name "Start reading"`. Expect: `expect --text "Following"` and `expect --text "Trending"`.
- Action: follow Climate from the rail. Command: `click --name "Follow Climate in Trending"`. Expect: Climate under Following. On this seed Trending hides because Climate was the only ranked desk (`expect-absent --text "Trending"`). `Unfollow Climate` is an accessible name on a check with no inner text, so prove it from `aria`, not `expect --text`.
- Action: capture the followed rail. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-followed-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-followed.png`.
- Action: unfollow. Command: `click --name "Unfollow Climate"`. Expect: `expect --text "Trending"`. Following stays as a heading with no Climate row. Capture `aria` to `artifacts/verify/evidence/sidebar-trending-unfollowed-aria.txt`.

## Gotchas

- `click --name "Follow Climate"` is home Similar News Topics. The rail plus must be `Follow Climate in Trending`.
- Climate is not in the guest Topics first five, so guest Trending is the proof it is not a Topics-rail leftover.
- Skip for now stores no desks. Do not choose Climate during onboarding if the journey needs it under Trending.
- example.com is a real network call. Offline, the fetch fails and the story should still exist.
- Several controls can be named "Climate". `click` uses the first button or link. The sidebar Trending name is a button and comes before the home link.
- `expect --text` reads `innerText`. Follow and unfollow on the rail are `aria-label` only. Use `click --name` and `aria` for those labels.
