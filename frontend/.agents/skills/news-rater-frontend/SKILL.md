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
| `src/app/account-api.service.ts` | HTTP client for the reader session. `me`, `signup`, `login`, `onboarding`, `finish`, `logout`. |
| `src/app/models.ts` | `Story`, `StorySummary`, `Article`, `BiasDistribution`, `CreateStoryRequest`, `Account`, `OfficeRoster`. |
| `src/app/app.routes.ts` | `''` → home, `reading` → stories this browser has opened, `stories/:id` → story, `review` opens the management Review queue tab, `management` outside the reader shell behind the administrator guard, `rating-system` → how we label coverage, `office` → who serves, `office/:branch` → one branch, `**` → home. |
| `src/app/shell/` | App chrome. Following or Topics, then Trending from `list()`, then Resources with Who serves (Judicial, Executive, Legislative). |
| `src/app/pages/home/` | Front page. The landing page shows My News Bias for a signed-in reader. |
| `src/app/pages/reading/` | Stories this browser has opened. |
| `src/app/my-news-bias/` | Landing card: reader name, opened story and article counts, coverage bar, and a link to what you're reading. |
| `src/app/similar-topics/` | Landing list of Business, Technology, Economy, and Media. A row shows a photo from current coverage of that desk when one exists. The name opens the desk. The plus follows it, or opens signup for a guest. On a wide canvas the list sits to the right of Latest News Stories, separated by a vertical rule. |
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

Account calls go through `AccountApiService`. `me`, `signup`, `login`, `onboarding`, and `finish` write the `account` signal. `logout` clears it. `me()` runs once at startup; a 204 sets null. Calls use `withCredentials: true`. Signup, login, and onboarding bodies are sent inline and are not interfaces in `models.ts`.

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

The reader sidebar keeps the Search icon at the top, left of the collapse control. The sidebar brand is the mark at the top left. The header starts with Did you hear the news on the left. When a reader is signed in, the header ends with their profile initials on the right. Clicking that profile opens Account, Subscription, and Preferences. Outline icons and no divider lines. A guest sees a prompt at the bottom: Keep the topics you follow, a short line, and a Log in button. A signed-in reader sees an account chip at the bottom: initials and the email name. It lists Following for a signed-in reader and Topics for a guest, then Trending desks ranked from current coverage (`trendingDesks` in `topics.ts`, scores by `storyTopic` plus `articleCount`). Resources sits under Trending, with Who serves as a dropdown of Judicial, Executive, and Legislative (`/office/:branch`). Following with no saved desks stays empty and does not fall back to the catalog. Trending hides when nothing ranks and omits every followed `topicIds` desk. A plus on Trending follows that desk (`Follow {label} in Trending`) or opens signup. A check on a followed rail desk unfollows it (`Unfollow {label}`). Under Following, hover covers the topic and the check as one row. Guest Topics is navigation only. Shell loads `list()` once on init. Follow and unfollow reuse `AccountApiService.onboarding`.

The front page is a finite edition (`edition()` in `front-page.ts`). On For you with no search, Daily Briefing sits to the left of the top story, separated by a vertical rule. Top News Stories sits directly below that card, in the same column width. The card uses the first pictured edition stories, at most eight. The list uses the first pictured edition stories, at most five. Each title on the card or in the list opens that briefing. A Top News Stories row keeps a compact bar and a coverage caption from the API percents. The lead prints a large underlined headline and attributed dek first, then the credited rounded photo, a publication count, and a compact bar. A story or Latest row with no photo stays off the landing page. The lead is the first pictured edition story. Remaining stories sit in topic desks side by side under a rule, with a vertical rule between neighboring desks and unequal widths: a wider featured desk, a supporting desk, and a narrow rail when a third desk is present. The featured desk opens on a large first story. The rail keeps the headlines on the left and small thumbnails on the right. A clustered overview that starts with `Reports on` is not shown as a dek. Topic sections and Latest keep a compact bar and do not print a coverage caption or article line. Latest News Stories lists at most eight articles from the day. A row shows the rounded briefing photo for that URL when the opened story has one, and otherwise the feed photo. The outlet's coverage bar sits under the headline. A known briefing also shows its publication count. The row opens the clustered briefing when this headline is an approved member of that published event. Otherwise it opens the briefing whose title is the headline. A headline waiting on review stays in the list and does not open the candidate event. It still opens the briefing whose title is the headline, or is created, then opened. A headline with neither is created, then opened, the same way a story link stays on this site. Coverage differences name headline emphasis when sides differ. Desk groups cap the rest of the edition. A guest with a lead photo still gets the first-visit dialog. Creating a story navigates to the new story page on success and surfaces the error string on failure. See `docs/reader-edition.md`.

`BiasBarComponent` reads `BiasDistribution` percents. Do not recompute sides in the template from raw article bias unless the task is to change that contract.

Chart axis labels are HTML, not SVG text, and they are never bold. SVG text inherits a heading's weight and scales with the view box, which is why a tick can look bold even when the stylesheet says 400. Use a normal element: `font-weight: 400`, `font-synthesis: none`, `font-variation-settings: 'wght' 400`, faint color, about 11px. The line and tooltip numbers may be heavier. The x and y ticks may not.

The story page opens on the headline and attributed dek. The photo and Coverage breakdown follow. Coverage breakdown lists publication count, rated articles, and Left, Center, and Right counts with the API percents. Untracked stays named beside that total. "How it’s being covered" comes after the briefing, with All, Left, Center, Right, and Untracked groups. Sources and evidence is a numbered list, then the article track. More stories like this follows the article. Those are other briefings whose titles share at least two content words with the open story. A row shows that briefing's photo when `imageUrl` is set. The block is omitted when none do.

`logoForDomain` returns a public logo path for a domain that has a mark on file. A domain without one shows no logo.

## Conventions

- Match existing component style: `standalone: true`, `styleUrl` (singular), templates in `.html`.
- Keep diffs small. No new dependencies unless the task needs one.
- `frontend/node_modules/`, `frontend/dist/`, and `frontend/.angular/` are gitignored.
