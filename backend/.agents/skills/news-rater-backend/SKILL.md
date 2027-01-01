---
name: news-rater-backend
description: >
  Spring Boot 3 / Java 21 backend for Did you hear the news, an intelligent
  news platform: one event, several outlet URLs, a short briefing, outlet
  labels used only to arrange coverage. H2 JPA, story CRUD, article fetch
  (readability4j/jsoup). Use when editing backend/, com.newsrater,
  /api/stories, ArticleFetchService, StoryService, OutletCatalog, or
  outlet/domain matching.
---

# Did you hear the news — backend

Repo-wide rules, the rule table, and how to prove a change live in the root [AGENTS.md](../../../../AGENTS.md). This file is the backend map. If they disagree, AGENTS.md and the ArchUnit / test checks win.

Intelligent news platform. A story is one event. The API returns that event once: fetched articles and a short summary the reader can start from. Outlet lean is stored on the outlet so the UI can arrange coverage. It is not a verdict on the article, and the API does not fact-check claims. The UI brand is "Did you hear the news". The repo, package, and database stay `news-rater` / `com.newsrater`.

The Angular UI lives in `frontend/` and calls this API. See `frontend/.agents/skills/news-rater-frontend` for component and client patterns.

## Run

From `backend/`:

```bash
mvn spring-boot:run
```

Local Docker uses `spring.profiles.active=local`, which loads the technology, economy, business, politics, and media ingest catalog from `application-local.properties`. The default file keeps the source list empty.

- Port **8080** (`src/main/resources/application.properties`).
- H2 file DB: `jdbc:h2:file:./data/newsrater` (relative to `backend/`). `backend/data/` is gitignored. Do not commit `*.mv.db` or lock files.
- Flyway owns the schema. `spring.jpa.hibernate.ddl-auto=validate`, `open-in-view=false`. `spring.flyway.baseline-on-migrate=true` and `baseline-version=0`. V1 copies a legacy `OUTLETS` / `STORIES` / `ARTICLES` file into the PUBLIC star.
- H2 console at `/h2-console` (user `sa`, empty password).
- Java 21, Spring Boot 3.3. Dependencies: web, security, data-jpa, validation, H2, jsoup, readability4j, Guava.

CORS allows `http://localhost:4200` and `http://127.0.0.1:4200` on `/api/**`, with credentials and allowed headers (`WebConfig`). Security uses that CORS config. The Angular dev server also proxies `/api` to 8080, so the browser is usually same-origin.

## Layout

Package `com.newsrater`:

| Layer | Role |
| --- | --- |
| `controller` | HTTP only. `StoryController` at `/api/stories`. `FeedController` serves `GET /api/feed`. `OfficeController` serves `GET /api/office`. `AccountController` → `AccountService`. |
| `service` | Orchestration, fetch, matching, bias math, summarization. |
| `repository` | Spring Data JPA. |
| `model` | JPA entities and enums. |
| `dto` | Records returned to the client. |
| `config` | CORS, and session auth. `AuthConfig` always provides the password encoder, a `UserDetailsService` that is not `AccountService`, and an `AuthenticationManager`. `SecurityConfig` is servlet-only so tests with no web server do not load the filter chain. |

Constructor injection. No field `@Autowired`.

## API

`FeedController` serves `GET /api/feed`. `storyId` is the published clustered briefing when this headline is an approved member of that event. A headline still on the review queue does not open the candidate event. Otherwise `storyId` is the briefing whose title is the headline and whose articles include the URL.

`OfficeController` serves `GET /api/office`. `OfficeRosterDto` is `syncedAt`, `holders`, `chambers`. A holder is `id`, `body`, `office`, `name`, `party`, `state`, `district`, `since`, `imageUrl`. `party` is the official roster label, or null. It is not an outlet lean and it is not a caucus. A chamber is `body`, `votingSeats`, `seatedVoting`, `vacant`, `nonVoting`, `complete`, `majorityParty`, `majorityThreshold`, `parties`, `nonVotingParties`. `majorityParty` is null unless that chamber is complete and one party reaches the threshold. `vacant` is zero unless the chamber is complete. `OfficeService` reads schema `office`. The scheduler polls while `news-rater.flags.office` is on. A failed fetch or a short page leaves the last good rows. `news-rater.flags.office-seed` inserts the checked-in roster when the table is empty. House and Senate refresh needs `news-rater.congress.api-key`. Empty skips Congress.

`StoryController` at `/api/stories`:

| Method | Path | Result |
| --- | --- | --- |
| `POST` | `/api/stories` | `201` + `StoryDto`. Body: `CreateStoryRequest` (`title` optional, `urls` required). |
| `GET` | `/api/stories` | `StorySummaryDto` list, newest first. |
| `GET` | `/api/stories/index` | `StorySearchHitDto` list, newest first. Stored photo and rated outlet names. No page fetch and no coverage curve. |
| `POST` | `/api/stories/distribution` | `BiasDistributionDto` for the opened story ids in `StoryIdsRequest`. Unknown and hidden ids are skipped. |
| `GET` | `/api/stories/{id}` | `StoryDto`, or `404`. |

`IllegalArgumentException` from `StoryService.create` becomes `400`.

`AccountController` at `/api/account` calls `AccountService` only. `GET /me` is 204 when the session is anonymous or the row is gone. Signup and login set a session. `PUT /onboarding` and `POST /finish` require that session. Errors are JSON `{ "message": string }`. `AccountDto` matches `Account` in `models.ts`: `email`, `onboarding`, `topicIds`.

`news-rater.flags.local-admin-login` is on in the local profile. `GET /api/account/local-admin` is 204 while that flag and an administrator email are set, and 404 otherwise. `POST /api/account/local-admin` signs in the first `news-rater.admin.emails` account, creating it when missing, and marks onboarding done. The login page shows Log in as admin only when the GET succeeds.

`ClusterController` at `/api/cluster` serves the review queue and `GET /api/cluster/watch` for an administrator session. A reader receives 403. `ClusterWatchDto` matches `ClusterWatch`: `enabled`, `lagAlert`, `driftAlert`, `unlabeled`, `oldestLagMs`, `corrections`, `decisions`, `correctionRate`, `reviewRate`, `recent`. A decision is `action`, `headline`, `occurredAt`. `ClusterWatchService` computes the snapshot. After ingest commits, `ClusterPipeline` calls `run()` when `news-rater.flags.cluster` is on. `news-rater.flags.management-writes` gates approve, reject, merge, split, and reassign. The actor is the account email.

`ManagementController` at `/api/management` serves the administrator section. `AdminGate.requireAdmin` guards every read; `requireWriter` also needs `news-rater.flags.management-writes` and guards only the two paths that change what readers see. Controllers never touch repositories: each method calls one service in `com.newsrater.management`. Definitions for every number are in [docs/management.md](../../../../docs/management.md); the endpoint table is in [docs/cluster-watch.md](../../../../docs/cluster-watch.md).

| Path | Service | Notes |
| --- | --- | --- |
| `GET /dashboard`, `GET /counts` | `ManagementDashboardService` | Site counts, attention list, site coverage, grouping summary, newest ten activity items |
| `GET /stories`, `GET /stories/{ref}` | `ManagementStoryService` | `filter`, `q`, `sort`, `order`, `from`, `to`, `source`, `ids` (≤ 200, comma), `page`, `size` (≤ 100). `total` is the whole filtered set, not the page. `q` also matches a story id or ref exactly |
| `GET /stories/{ref}/development` | `ManagementStoryService` | `metric` (`articles`, `sources`, `coverage`, `confidence`), `range` (`1h`, `24h`, `7d`, `all`). Stored history only. `confidence` is always unavailable |
| `POST /changes/preview`, `POST /changes`, `POST /changes/{id}/undo` | `ManagementChangeService` | Preview is admin and answers `allowed=false` with a `blockedReason`; apply and undo need the writer gate |
| `GET /review-items`, `POST /review-items/{id}/answer`, `GET /review-history` | `ManagementReviewService` | Answers that only record a verdict stay available in read-only mode; the rest answer `BLOCKED_READ_ONLY`. History rows are not rewritten |
| `GET /coverage` | `ManagementCoverageService` | Every published story, equal to `BiasDistributionService` for the same articles |
| `GET /news-sources`, `GET /news-sources/{code}`, `POST /news-sources/{code}/approve` | `ManagementSourceService` | One row per publication with its feeds nested; possible duplicates are flagged, never merged. Approve needs the writer gate |
| `GET /recent-activity`, `/summary`, `/volume`, `/{id}` | `ManagementActivityService` | Cursor paged feed, underlying counts, volume, and one event. Grouping is presentation only |
| `GET /health` | `ManagementHealthService` | Eight processes |
| `GET /events` | `ManagementEvents` | SSE: `ready` on connect, named `change` events, heartbeat every `news-rater.management.heartbeat` |

Wire rules for these DTOs: never NaN or Infinity (divide only when the denominator is positive, else null), lists are never null, times are ISO-8601 UTC, and every value is a code, a number, a name, or a headline — never a sentence. The UI writes the prose.

Counts keep the article states apart: a published article is a `PUBLIC.fact_article` row, a grouped article is an `APPROVED` membership, waiting is `PENDING`, and left out is `REJECTED` or `UNPUBLISHABLE`. Never report a membership count as an article count.

`urls` is a JSON array. Each string may contain newline-separated URLs; `StoryService` splits, trims, and de-dupes.

### Response shapes

`StoryDto`: `id`, `title`, `summary`, `origin` (`MANUAL` or `CLUSTERED`), `createdAt`, `distribution`, `articles`, `notes`.

`StorySummaryDto`: `id`, `title`, `createdAt`, `articleCount` (public article total), `distribution`, `imageUrl` (lead image from the first OK article that has one), `summary` (one sentence from fetched reporting, or null), `difference`, `sources`, `sides`, `reading` (publication counts and attributed reading).

`StorySearchHitDto`: `id`, `title`, `createdAt`, `articleCount`, `imageUrl` (the same stored-photo rule, never a live fetch), `summary` (cluster overview, or the fetched lede for a manual briefing), `outletNames` (rated outlet names, untracked domains omitted). Empty `CLUSTERED` stories are left out.

`CoveragePointDto`: `side`, `outletName`, `text`, `url`. `difference` has two points when two sides lead with different facts, and is empty when the ledes overlap or only one side was fetched.

`RatedSourceDto`: `side`, `outletName`. One entry per rated article, including a failed fetch. Unrated domains are omitted. These are the outlets behind the bar counts.

`SideHeadlineDto`: `side` (`LEFT`, `CENTER`, or `RIGHT`), `outletName`, `title`. One headline per side: the first fetched-ok article with a title. Lean Left counts as Left, Lean Right as Right. Untracked and failed fetches are omitted.

`ArticleDto`: `id`, `url`, `domain`, `title`, `excerpt`, `imageUrl`, `publishedAt`, `outletName`, `bias` (enum name), `biasLabel`, `displayBias`, `fetchStatus` (`OK` or `FAILED`), `fetchError`.

`BiasDistributionDto`: counts `left`, `center`, `right`, `untracked`, `trackedTotal`, and integer percents `leftPct`, `centerPct`, `rightPct`. Percents are of **tracked** articles only. `untracked` is excluded from the percentage base.

Keep DTO records and `frontend/src/app/models.ts` in sync when adding fields.

## Create flow

`StoryService.create`:

1. Normalize URLs. Reject when none remain.
2. New `Story` with origin `MANUAL`. Blank title becomes `"Untitled story"`, then the first OK headline if the request title was blank.
3. For each URL: `DomainUtil.registrableDomain`, `OutletMatcher.match` (empty means untracked), `ArticleFetchService.fetch`.
4. A fetch failure is stored as `FetchStatus.FAILED` with `fetchError`. It does not abort the story.
5. `Summarizer.summarize` sets the story summary.
6. Save and return `StoryDto` with `BiasDistributionService.compute`.

`Article.story` is required. Ingest does not write this table. Manual paste always sets the story via `Story.addArticle`.

## Outlet labels

These labels arrange coverage on the platform. They are not a bias product and not a factuality score.

`Bias`: `LEFT`, `LEAN_LEFT`, `CENTER`, `LEAN_RIGHT`, `RIGHT`, `UNTRACKED`.

`side()` folds the five leans into `LEFT` / `CENTER` / `RIGHT`. `UNTRACKED` has a null side and is left out of the bar.

`OutletCatalog` inserts a starter US catalog domain on startup when that domain is missing. An existing row is left as it is. Ratings are a demo catalog, not a measured source. Factuality and ownership stay null. Adding an outlet means adding a row in `OutletCatalog.catalog`.

`OutletMatcher` looks up the registrable domain (`DomainUtil`, Guava `InternetDomainName`). Subdomains map to the same outlet as the registrable domain.

Article bias is `outlet.getBias()`, or `UNTRACKED` when there is no outlet. `outletName` falls back to the domain.

## Fetch and summary

`ArticleFetchService` uses Jsoup (8s timeout, browser user-agent) plus readability4j. It returns `FetchResult` and does not throw for a bad page. Lead image is typically `og:image`. Excerpt is capped.

`Summarizer` is the interface. `ExtractiveSummarizer` is the implementation. Do not call an LLM unless the task explicitly asks for one.

## Conventions

- Match surrounding style. Small diffs. Do not add tests unless asked.
- Do not commit `backend/data/`, `backend/target/`, or `*.class`.
- `CLUSTERED` stories are written by the clustering job in [docs/cluster.md](../../../../docs/cluster.md). Manual paste stays `MANUAL`.
