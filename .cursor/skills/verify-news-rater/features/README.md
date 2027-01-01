# Did you hear the news verification map

Read this index, then the feature file. The harness is `scripts/control-news-rater`.

## Baseline preconditions

- `scripts/control-news-rater up` on a fresh H2 directory. Doctor must print `doctor ok`.
- The fresh database has no stories. The home empty state is the path that needs no seed.
- Do not point the harness at port 4200 or 8080.
- There is no create form. `POST /api/stories` is API-only.

## Driving conventions

- Start from `/` unless the feature says otherwise.
- Click with `click --name` using the accessible name.
- `fill --name --text` types into the control with that exact label. A password field is included.
- `expect --text` polls until the copy is present. `expect-absent --text` polls until it is gone.
- Screenshots go to `artifacts/verify/evidence/`.
- `down` removes the instance and keeps evidence.

## Proof and skip reporting

- Record the feature id with the screenshot.
- If a journey needs a story and the database has none, stop and say which precondition failed.
- Do not call the empty home a pass for story detail, topic match copy, or the bias bar.

## Features

- [Home list](home-list.md) covers empty, load error, and a populated front page.
- [My News Bias](my-news-bias.md) covers the landing card and the reading list.
- [Similar News Topics](similar-topics.md) covers the landing list of Business, Technology, Economy, Politics, and Media.
- [Reader edition](reader-edition.md) covers the empty home, then the lead headline before the photo, publication count, Latest photo, the story article track, and coverage above the story photo.
- [Daily feed](daily-feed.md) covers Latest with no articles in the last day, and a populated list when ingest rows exist.
- [Topic filter](topic-filter.md) covers `?topic=` and subtopics.
- [Story detail](story-detail.md) covers the story page, the article track, coverage above the photo, Similar News Topics for the matching desk, and More stories like this.
- [Bias distribution](bias-distribution.md) covers percents of tracked outlets only.
- [Create story API](create-story-api.md) covers `POST /api/stories`. There is no UI for it.
- [Welcome dialog](welcome-dialog.md) covers the first-visit dialog when the lead story has a photo.
- [Rating system](rating-system.md) covers the methodology page.
- [Cluster review](cluster-review.md) covers the empty Needs review page for an administrator.
- [Cluster watch](cluster-watch.md) covers Stories, System health, and Algorithm performance for an administrator. The old clustering address opens Stories.
- [Management](management.md) covers the empty Management pages: `management-overview`, `management-nav`, `management-live`, `management-stories`, `management-needs-review`, `management-coverage`, `management-news-sources`, `management-performance`, `management-health`, and `management-activity`.
- [Account onboarding](account-onboarding.md) covers signup, three desks, finish, logout, and a return login that stays on the front page.
- [Office roster](office-roster.md) covers Who serves: the seated roster and an empty list.
- [Sidebar trending](sidebar-trending.md) covers Trending desks from coverage, follow from the rail, and unfollow.
- [Search panel](search-panel.md) covers opening search, the trending rows, and a title match that opens the briefing.
