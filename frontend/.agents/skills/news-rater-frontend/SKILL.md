---
name: news-rater-frontend
description: >
  Angular 21 frontend for Did you hear the news, an intelligent news platform:
  one event read once, with outlets arranged around that briefing. Story list
  and detail, article track, coverage curve as a reading aid. Use when
  editing frontend/, Angular components, StoryApiService, AccountApiService,
  bias-bar, outlet logos, or the /api proxy.
---

# Did you hear the news — frontend

Repo-wide rules, the rule table, and how to prove a change live in the root [AGENTS.md](../../../../AGENTS.md). This file is the frontend map. If they disagree, AGENTS.md and the lint check win.

Intelligent news platform. The reader opens one event and reads it. Outlets sit around that briefing so they can follow a line back to the original reporting. The coverage curve and outlet labels arrange that reading. They stay secondary to the story. The brand in the masthead is "Did you hear the news". The repo folder is still `news-rater`.

Copy, empty states, and new surfaces should sound like a place to read the news. Keep Left/Center/Right labels as quiet utilities. `/rating-system` explains how those labels arrange coverage. Do not add further screens whose purpose is rating outlets or checking claims.

Angular 21 app that lists stories, creates one from pasted URLs, and shows that reading. The API is the Spring app in `backend/`. See `backend/.agents/skills/news-rater-backend` for DTOs, ingestion, and how outlet labels are stored.

## Run

From `frontend/`:

```bash
npm start
```

Dev server uses `proxy.conf.json`: `/api` → `http://localhost:8080`. Start the backend first or list/create calls fail. Direct browser calls to `:8080` also work; `WebConfig` allows origin `http://localhost:4200`.

Scripts: `npm start` (`ng serve`), `npm run build`, `npm test` (Karma). Do not add tests unless asked.

## Layout

Standalone components only. `HttpClient` and the router are provided in `app.config.ts`.

| Path | Role |
| --- | --- |
| `src/app/story-api.service.ts` | HTTP client for stories, the feed, cluster review, cluster watch, and the office roster. Base path `/api/stories`. |
| `src/app/account-api.service.ts` | HTTP client for the reader session. `me`, `signup`, `login`, `localAdminLoginAvailable`, `localAdminLogin`, `onboarding`, `finish`, `logout`. |
| `src/app/models.ts` | `Story`, `StorySummary`, `Article`, `BiasDistribution`, `CreateStoryRequest`, `Account`, `OfficeRoster`. |
| `src/app/app.routes.ts` | `''` → home, `reading` → stories this browser has opened, `stories/:id` → story, `review` opens the management Review queue tab, `management` outside the reader shell behind the administrator guard, `rating-system` → how we label coverage, `office` → who serves, `office/:branch` → one branch, `**` → home. |
| `src/app/shell/` | App chrome. Following or Topics, then Trending from `list()`, then Resources with Who serves (Judicial, Executive, Legislative). |
| `src/app/pages/home/` | Front page. The landing page shows My News Bias for a signed-in reader. |
| `src/app/pages/reading/` | Stories this browser has opened. |
| `src/app/my-news-bias/` | Landing card: reader name, opened story and article counts, coverage bar, and a link to what you're reading. |
| `src/app/similar-topics/` | Landing list of Business, Technology, Economy, Politics, and Media. A story page passes the matching desk only. A row shows a photo from current coverage of that desk when one exists. The name opens the desk. The plus follows it, or opens signup for a guest. On a wide canvas the list sits to the right of Latest News Stories, separated by a vertical rule. |
| `src/app/pages/story/` | One story and its articles. |
| `src/app/pages/rating-system/` | Static page explaining outlet labels and the coverage bar. |
| `src/app/pages/office/` | Who serves. Three equal branches from `StoryApiService.office()`. |
| `src/app/pages/management/` | Administrator monitor outside the reader shell. The sidebar has Management and Monitoring dropdowns. Management lists Overview, Stories, Needs review, Political coverage, and News sources. Monitoring lists Algorithm performance, System health, and Recent activity. |
| `src/app/bias-bar/` | Left / Center / Right bar. |
| `src/app/article-card/outlet-skins.ts` | Logo path for a domain that has a mark on file. |
| `src/styles.css` | Shared styles. Component CSS stays next to the component. |

Components import what they use (`CommonModule`, `FormsModule`, `RouterLink`, child components). Constructor injection for `StoryApiService`, `AccountApiService`, and `Router`.

## API boundary

Do not call `HttpClient` from components. Story calls go through `StoryApiService`:

- `list(): Observable<StorySummary[]>`
- `searchIndex(): Observable<StorySearchHit[]>` — search panel rows. No coverage curve.
- `get(id): Observable<Story>`
- `distributionFor(ids): Observable<BiasDistribution>` — combined Left / Center / Right coverage for opened story ids
- `create(request): Observable<Story>` — `{ title?: string; urls: string[] }`
- `feed(): Observable<FeedItem[]>`
- `office(): Observable<OfficeRoster>`
- `watch()` is gone. Clustering is watched at `/management?tab=clustering`.

Account calls go through `AccountApiService`. `me`, `signup`, `login`, `localAdminLogin`, `onboarding`, and `finish` write the `account` signal. `logout` clears it. `me()` runs once at startup; a 204 sets null. `localAdminLoginAvailable` is true when the local profile offers Log in as admin. Calls use `withCredentials: true`. Signup, login, and onboarding bodies are sent inline and are not interfaces in `models.ts`.

Home pastes URLs into a textarea and sends them as `urls`. Title is optional.

When a response field is added or renamed, update `models.ts` and the backend DTO in the same change. Shapes today:

- `Story`: `id`, `title`, `summary`, `origin`, `createdAt`, `distribution`, `articles`, `notes` (`EditorialNote`, optional on older responses).
- `StorySummary`: `id`, `title`, `createdAt`, `articleCount`, `distribution`, `imageUrl`, `summary`, `difference` (`CoveragePoint`: `side`, `outletName`, `text`, `url`), `sources` (`RatedSource`: `side`, `outletName`), `sides` (`SideHeadline`: `side`, `outletName`, `title`), `reading` (`Reading`, optional on older responses). `articleCount` is the public article total. Publication counts live on `reading`.
- `StorySearchHit`: `id`, `title`, `createdAt`, `articleCount`, `imageUrl`, `summary`, `outletNames`. Matches `StorySearchHitDto`. The search panel uses this instead of `StorySummary`.
- `Article`: `id`, `url`, `domain`, `title`, `excerpt`, `imageUrl`, `publishedAt`, `outletName`, `bias`, `biasLabel`, `displayBias`, `fetchStatus` (`OK` | `FAILED`), `fetchError`.
- `BiasDistribution`: counts `left`, `center`, `right`, `untracked`, `trackedTotal`, percents `leftPct`, `centerPct`, `rightPct`.
- `Account`: `email`, `onboarding` (`choose`, `ready`, or `done`), `topicIds`. Matches `AccountDto`.

Percents are of tracked articles. `untracked` is a count, not part of the bar. `fetchStatus: FAILED` still renders the article with `fetchError`.

## UI

Reader chrome uses regular glass: translucent fill, blur, and a hairline highlight on the sticky header, sidebar, mobile tab bar, search panel, profile menu, more-topics menu, and the welcome and onboarding cards. That chrome floats inset from the window with rounded corners. The mobile tab bar is a capsule. Headlines, photos, the Daily Briefing card, and story copy stay on solid surfaces. Landing photos, the Daily Briefing card, My News Bias, and the welcome card use the larger continuous radii (`--radius-photo`, `--radius-card`). The Daily Briefing photo uses a concentric inner radius. A photo credit that sits on the lead image uses clear glass. `prefers-reduced-transparency` and a missing `backdrop-filter` restore the opaque chrome fills. Management uses the same glass split: the rail and top bar float inset with regular glass, and dialogs, drawers, menus, toasts, and the daily-review settings popover use overlay glass. KPI tiles, section panels, tables, charts, and copy stay on solid surfaces. Management tiles and panels use the larger continuous radii (`--m-radius-tile`, `--m-radius-panel`).

The reader sidebar keeps the Search icon at the top, left of the collapse control. The sidebar brand is the mark at the top left. The header starts with Did you hear the news on the left. When a reader is signed in, the header ends with their profile initials on the right. Clicking that profile opens Account, Subscription, and Preferences. Outline icons and no divider lines. A guest sees a prompt at the bottom: Keep the topics you follow, a short line, and a Log in button. A signed-in reader sees an account chip at the bottom: initials and the email name. It lists Following for a signed-in reader and Topics for a guest, then Trending desks ranked from current coverage (`trendingDesks` in `topics.ts`, scores by `storyTopic` plus `articleCount`). Resources sits under Trending, with Who serves as a dropdown of Judicial, Executive, and Legislative (`/office/:branch`). Following with no saved desks stays empty and does not fall back to the catalog. Trending hides when nothing ranks. A followed desk stays in Trending in the same place. Follow and unfollow change the check on that row and leave the sidebar lists, and the current front page order, where they are. Following membership and For you ranking catch up on the next navigation. A plus on Trending follows that desk (`Follow {label} in Trending`) or opens signup. A check on that Trending row unfollows it (`Unfollow {label} in Trending`). A check on a followed rail desk under Following unfollows it (`Unfollow {label}`). Under Following and Trending, hover covers the topic and the follow control as one row. Guest Topics is navigation only. Shell loads `list()` once on init. Follow and unfollow reuse `AccountApiService.onboarding`.

The front page is a finite edition (`edition()` in `front-page.ts`). On For you with no search, Daily Briefing sits to the left of the top story, separated by a vertical rule. Top News Stories sits directly below that card, in the same column width. The card uses the first pictured stories of the reader's edition, at most eight. Saved desks lead that ranking. The list uses those same pictured stories, at most five. The lead headline on the card opens that briefing. Each title in the list opens that briefing. The briefing lead and the top story are the same pictured lead. A Top News Stories row keeps a compact bar and a coverage caption from the API percents. The lead prints a large headline and attributed dek first, then the credited rounded photo, a publication count, and a compact bar. A story or Latest row with no photo stays off the landing page. The lead is the first pictured story of the reader's edition. Top stories then shows the other pictured stories under the lead on For you, at most four, each with a photo, headline, an attributed dek when one exists, a compact coverage bar, and a coverage caption. On topic pages the other pictured top stories under the lead stay capped at two. Those supporting stories stay out of the topic desks. Remaining stories sit in topic desks side by side under a rule, with a vertical rule between neighboring desks and unequal widths: a wider featured desk, a supporting desk, and a narrow rail when a third desk is present. The featured desk opens on a large first story. The rail keeps the headlines on the left and small thumbnails on the right. A clustered overview that starts with `Reports on` is not shown as a dek. Topic sections and Latest keep a compact bar and do not print a coverage caption or article line. A topic page heading and a story kicker name the desk in catalog case, such as Politics. Latest News Stories lists at most eight articles from the day. A row names the desk in catalog case, such as Technology. A row shows the rounded briefing photo for that URL when the opened story has one, and otherwise the feed photo. The outlet's coverage bar sits under the headline. A known briefing also shows its publication count. The row opens the clustered briefing when this headline is an approved member of that published event. Otherwise it opens the briefing whose title is the headline. A headline waiting on review stays in the list and does not open the candidate event. It still opens the briefing whose title is the headline, or is created, then opened. A headline with neither is created, then opened, the same way a story link stays on this site. Coverage differences name headline emphasis when sides differ. Desk groups cap the rest of the edition. A guest with a lead photo still gets the first-visit dialog. Creating a story navigates to the new story page on success and surfaces the error string on failure. See `docs/reader-edition.md`.

`BiasBarComponent` reads `BiasDistribution` percents. Do not recompute sides in the template from raw article bias unless the task is to change that contract.

Chart axis labels are HTML, not SVG text, and they are never bold. SVG text inherits a heading's weight and scales with the view box, which is why a tick can look bold even when the stylesheet says 400. Use a normal element: `font-weight: 400`, `font-synthesis: none`, `font-variation-settings: 'wght' 400`, faint color, about 11px. The line and tooltip numbers may be heavier. The x and y ticks may not.

The story page opens on the headline. All, Left, Center, and Right groups follow, with no heading above those controls. The photo comes after that reading, with no credit line and no briefing list under it. Coverage breakdown lists publication count, then Left, Center, and Right as article counts with the API percents. Rated articles and Untracked sit under that list. When nothing is labeled, the card says so and still names the Untracked count. On a wide canvas that breakdown sits to the right of the opening. Similar News Topics sits under Coverage breakdown and lists the desk that matches the story title. The block is omitted when no desk matches. More stories like this sits under that rail. Those are other briefings whose titles share at least two content words with the open story. A row shows that briefing's photo when `imageUrl` is set. The block is omitted when none do. The article track follows in the region named Sources. Each source row keeps the outlet, headline, time, and a quiet lean label.

`logoForDomain` returns a public logo path for a domain that has a mark on file. A domain without one shows no logo.

## Conventions

- Match existing component style: `standalone: true`, `styleUrl` (singular), templates in `.html`.
- Keep diffs small. No new dependencies unless the task needs one.
- `frontend/node_modules/`, `frontend/dist/`, and `frontend/.angular/` are gitignored.
