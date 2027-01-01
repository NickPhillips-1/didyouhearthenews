# Did you hear the news

One event, read once. The briefing is the product. The outlets that covered it sit around that reading so you can open the original reporting. Outlet lean is a demo catalog used to arrange coverage.

Angular 21 UI in `frontend/`. Spring Boot 3 / Java 21 API in `backend/`. The app runs locally. There is no hosted deploy yet.

## Clone

```bash
git clone https://github.com/NickPhillips-1/didyouhearthenews.git
cd didyouhearthenews
```

## What a reader can open

| Surface | What it does |
| --- | --- |
| Front page `/` | A finite edition of events. Empty copy is "No stories yet." |
| Story `/stories/:id` | One briefing, then the sources that covered it. |
| Latest | Headlines from the last day, on the front page. |
| Search | A panel over the shell that matches loaded briefings. |
| Account | Sign up, log in, choose desks, and set appearance. |
| Who serves `/office` | Executive, Legislative, and Judicial. |
| How we label coverage `/rating-system` | How coverage is labeled. |

Manual story create is `POST /api/stories`.

## Quick start with Docker

From the repo root:

```bash
docker compose up
```

Open [http://localhost:4200](http://localhost:4200). The API is [http://localhost:8080](http://localhost:8080). This stack sets `SPRING_PROFILES_ACTIVE=local`, so ingest loads the technology, economy, business, media, and U.S. politics catalog. The login page offers **Log in as admin** while that profile is on.

House and Senate refresh needs a Congress.gov key. Put it in `.env` at the repo root (gitignored):

```
NEWS_RATER_CONGRESS_API_KEY=your-key
```

An empty key skips that refresh and keeps the last roster.

Packaged jar and nginx images:

```bash
docker compose -f docker-compose.packaged.yml up --build
```

The packaged stack serves the same ports. It uses the default Spring profile, whose ingest source list is empty.

## Run on the host

Prerequisites: Java 21, Maven, Node 20 or newer.

Backend, with the local catalog:

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Frontend, in a second terminal:

```bash
cd frontend
npm ci
npm start
```

Open [http://localhost:4200](http://localhost:4200). The UI proxies `/api` to port 8080.

The default profile keeps the ingest source list empty, so `mvn spring-boot:run` without `local` leaves the home page showing "No stories yet."

## Local URLs

- UI: [http://localhost:4200](http://localhost:4200)
- API health: [http://localhost:8080/actuator/health](http://localhost:8080/actuator/health)
- Swagger: [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- H2 console: [http://localhost:8080/h2-console](http://localhost:8080/h2-console) (user `sa`, empty password)

## Tests

```bash
cd backend && mvn -q test
cd frontend && npm ci && npm run lint && npm test -- --watch=false && npm run build
node scripts/check-dto-contract.mjs
bash scripts/run-tla.sh
```

Frontend unit tests need Chrome. The TLA script needs Java 21.

UI journeys run on an isolated stack with its own ports and a fresh empty database:

```bash
npm ci --prefix scripts/control
npx --prefix scripts/control playwright install chromium
scripts/control-news-rater up
scripts/control-news-rater doctor
scripts/control-news-rater down
```

Evidence stays under `artifacts/verify/evidence/`. See [`.cursor/skills/verify-news-rater`](.cursor/skills/verify-news-rater/SKILL.md).

## Repo layout

| Path | Role |
| --- | --- |
| `frontend/` | Angular 21 app |
| `backend/` | Spring Boot API, H2, Flyway |
| `docs/` | Product and operator docs |
| `scripts/` | Contract checks, TLA runner, verification driver |
| `docker-compose.yml` | Local reload stack |
| `formal/` | TLA+ model of story create |
| `ml/` | Headline-window lean train and eval |

## Further reading

- [Reader edition](docs/reader-edition.md)
- [Roadmap](docs/roadmap.md)
- [Ingest](docs/ingest.md)
- [Clustering](docs/cluster.md)
- [Management](docs/management.md)
- [Observability](docs/ops/observability.md)
- [AGENTS.md](AGENTS.md) for contributors
