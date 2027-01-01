# Sidebar trending

Trending lists desks ranked from stories already in the catalog. A guest can open a desk or go to signup. A signed-in reader can follow from Trending, and the desk stays in that same Trending spot.

## Sub-features

- `sidebar-trending-empty`: a fresh database has no Trending section.
- `sidebar-trending-guest`: an Economy story puts Economy under Trending for a guest.
- `sidebar-trending-follow`: Follow Economy in Trending keeps that desk in Trending. The sidebar lists stay put. Following picks up Economy on the next navigation.
- `sidebar-trending-unfollow`: Unfollow Economy in Trending leaves Economy in Trending. Following drops Economy on the next navigation.

## How to get to it (user POV)

- Open the site root. The sidebar is labeled Sections.
- With no stories, Following or Topics is present and Trending is not.
- After an Economy story exists, Trending lists Economy. The desk name opens `?topic=economy`.
- The plus on that row is named Follow Economy in Trending.
- A signed-in reader with Economy followed still sees it in Trending, in the same place. Following stays as it was until the next navigation. The Trending check is Unfollow Economy in Trending. After the next navigation, Following lists Economy and the check is Unfollow Economy.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok` on a fresh database. A fresh database cannot prove Trending until a story exists. Seed via `POST /api/stories` the same way as [create-story-api.md](create-story-api.md). This email must not already exist.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "No stories yet"` and `expect-absent --text "Trending"`.
- Action: capture the empty rail. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-empty-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-empty.png`.
- Action: create an Economy story on the doctor API. Command: `curl -s -X POST "$API/api/stories" -H 'content-type: application/json' -d '{"title":"Inflation cools for a third month","urls":["https://example.com/verify"]}'`. Expect: HTTP 201 and a JSON `id`. `$API` is the doctor line starting with `api`.
- Action: reload home. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "Trending"` and `expect --text "Economy"`.
- Action: capture guest Trending. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-guest-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-guest.png`.
- Action: open the Economy desk in the rail. Command: `click --name "Economy"`. Expect: the URL includes `topic=economy`.
- Action: sign up. Command: `goto /signup`, `fill --name "Email" --text "reader.sidebar-trending@example.test"`, `fill --name "Password" --text "NewsRater123!"`, `click --name "Sign up"`. Expect: `expect --text "Choose at least 3 desks"`.
- Action: skip desks so Economy is not in `topicIds`. Command: `click --name "Skip for now"`. Expect: `expect --text "Your front page is ready"`. Then `click --name "Start reading"`. Expect: `expect --text "Following"` and `expect --text "Trending"`.
- Action: follow Economy from the rail. Command: `click --name "Follow Economy in Trending"`. Expect: Economy stays under Trending. Following still has no Economy row. `Unfollow Economy in Trending` is an accessible name on a check with no inner text, so prove it from `aria`, not `expect --text`.
- Action: capture the followed rail. Command: `aria` saved to `artifacts/verify/evidence/sidebar-trending-followed-aria.txt` and `screenshot artifacts/verify/evidence/sidebar-trending-followed.png`.
- Action: open Economy, then return home so the sidebar can catch up. Command: `click --name "Economy"`, then `goto /`. Expect: Following lists Economy. Capture `aria` to `artifacts/verify/evidence/sidebar-trending-following-aria.txt`.
- Action: unfollow from Trending. Command: `click --name "Unfollow Economy in Trending"`. Expect: Trending still lists Economy. Following still lists Economy until the next navigation. Capture `aria` to `artifacts/verify/evidence/sidebar-trending-unfollowed-aria.txt`.

## Gotchas

- The rail plus must be `Follow Economy in Trending`. After follow, that same row stays in Trending and the check is `Unfollow Economy in Trending`. Following does not insert the desk until the next navigation.
- Guest Topics already lists Economy. Guest Trending is the proof that coverage ranks the desk, not that the name is absent from Topics.
- Skip for now stores no desks. Do not choose Economy during onboarding if the journey needs it under Trending.
- example.com is a real network call. Offline, the fetch fails and the story should still exist.
- Several controls can be named "Economy". `click` uses the first button or link. The sidebar Trending name is a button and comes before the home link.
- `expect --text` reads `innerText`. Follow and unfollow on the rail are `aria-label` only. Use `click --name` and `aria` for those labels.
