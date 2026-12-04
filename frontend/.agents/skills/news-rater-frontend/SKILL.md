---
name: news-rater-frontend
description: >
  Angular 21 frontend for Did you hear the news, an intelligent news platform:
  one event read once, with outlets arranged around that briefing. Story list
  and detail, article track, coverage curve as a reading aid. Use when
  editing frontend/, Angular components, StoryApiService, bias-bar,
  outlet logos, or the /api proxy.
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
| `src/app/story-api.service.ts` | Only HTTP client. Base path `/api/stories`. |
| `src/app/models.ts` | `Story`, `StorySummary`, `Article`, `BiasDistribution`, `CreateStoryRequest`. |
| `src/app/app.routes.ts` | `''` → home, `stories/:id` → story, `rating-system` → how we label coverage, `**` → home. |
| `src/app/pages/home/` | Create form and story list. |
| `src/app/pages/story/` | One story and its articles. |
| `src/app/pages/rating-system/` | Static page explaining outlet labels, the coverage bar, and Gaps. |
| `src/app/bias-bar/` | Left / Center / Right bar. |
| `src/app/article-card/outlet-skins.ts` | Logo path for a domain that has a mark on file. |
| `src/styles.css` | Shared styles. Component CSS stays next to the component. |

Components import what they use (`CommonModule`, `FormsModule`, `RouterLink`, child components). Constructor injection for `StoryApiService` and `Router`.

## API boundary

Do not call `HttpClient` from components. Add methods on `StoryApiService`:

- `list(): Observable<StorySummary[]>`
- `get(id): Observable<Story>`
- `create(request): Observable<Story>` — `{ title?: string; urls: string[] }`

Home pastes URLs into a textarea and sends them as `urls`. Title is optional.

When a response field is added or renamed, update `models.ts` and the backend DTO in the same change. Shapes today:

- `Story`: `id`, `title`, `summary`, `origin`, `createdAt`, `distribution`, `articles`.
- `StorySummary`: `id`, `title`, `createdAt`, `articleCount`, `distribution`, `imageUrl`, `summary`, `difference` (`CoveragePoint`: `side`, `outletName`, `text`, `url`), `sources` (`RatedSource`: `side`, `outletName`), `sides` (`SideHeadline`: `side`, `outletName`, `title`).
- `Article`: `id`, `url`, `domain`, `title`, `excerpt`, `imageUrl`, `publishedAt`, `outletName`, `bias`, `biasLabel`, `fetchStatus` (`OK` | `FAILED`), `fetchError`.
- `BiasDistribution`: counts `left`, `center`, `right`, `untracked`, `trackedTotal`, percents `leftPct`, `centerPct`, `rightPct`.

Percents are of tracked articles. `untracked` is a count, not part of the bar. `fetchStatus: FAILED` still renders the article with `fetchError`.

## UI

Latest, under the front page, lists at most eight articles from the day. A row shows the briefing photo for that URL when the opened story has one, and otherwise the feed photo. The outlet's coverage bar sits under the headline. The row opens that briefing. A headline without one is created, then opened, the same way a story link stays on this site. Home leads with the article photo, the title on that photo, and the coverage bar on the photo. Nothing sits under that photo. A lead with no photo keeps the headline, a one-sentence summary, the thin bar, and rated counts such as "1 Center · 1 Right". Unrated outlets are a separate count. When that text lead has two sides with different facts, "How coverage differs" quotes each lede and links the article. The photo and the title open the story. A blindspot row follows for a non-lead story whose Left or Right percent is at least 60 and strictly the largest. Creating a story navigates to the new story page on success and surfaces the error string on failure.

`BiasBarComponent` reads `BiasDistribution` percents. Do not recompute sides in the template from raw article bias unless the task is to change that contract.

The story rail opens with Coverage Details, then Bias distribution: total sources, Leaning Left, Leaning Right, Center, when the briefing was created, and the leading share from `leftPct`, `centerPct`, and `rightPct`. A tie names each side, such as "50% Left and 50% Right". Outlets with a five-point lean stack in equal columns under that bar. Untracked outlets sit in a row beneath the columns and stay off the bar. Choosing either opens that article. More stories like this follows the bias bar. Those are other briefings whose titles share at least two content words with the open story. A row shows that briefing's photo when `imageUrl` is set. The block is omitted when none do. A column rule separates that rail from the briefing. On a narrow screen the rule is a horizontal line above the rail.

`logoForDomain` returns a public logo path for a domain that has a mark on file. A domain without one shows no logo.

## Conventions

- Match existing component style: `standalone: true`, `styleUrl` (singular), templates in `.html`.
- Keep diffs small. No new dependencies unless the task needs one.
- `frontend/node_modules/`, `frontend/dist/`, and `frontend/.angular/` are gitignored.
