---
name: fix-vulnerabilities
description: >-
  Close GitHub dependency alerts from a pasted security list. Use when the
  user pastes alert blocks that contain a title ending in #N, a severity,
  Direct or Transitive, "Detected in <package> (npm|Maven)", and a
  package-lock.json or pom.xml path, or when fix-vulnerabilities is spawned
  with that paste.
---

# Fix pasted vulnerabilities

The input is a GitHub dependency-alert paste. A passing mention of a CVE is not a run. No paste: stop and say so. Do not ask a question.

Do not commit or open a PR unless the kickoff says to. Do not dismiss alerts on GitHub. The lockfile change closes them after it lands on the default branch.

Do not copy pstack skills into this repo. A spawned worker reads poteto-mode `worker.md` before this file.

## Spawn

One `generalPurpose` worker. The feature model line is `auto`, so omit `model`. Kickoff:

1. `Read <pstack poteto-mode>/worker.md before anything else.`
2. `Read .cursor/skills/fix-vulnerabilities/SKILL.md and follow it.`
3. The alert paste, unchanged.

The bar is the list under Prove. Add no further round.

## Run

From the repo root, save the paste to a file or pipe it on stdin, then:

1. `scripts/fix-vulnerabilities.sh --dry-run alerts.txt` — or `pbpaste | scripts/fix-vulnerabilities.sh --dry-run`
2. `scripts/fix-vulnerabilities.sh alerts.txt` — add `--prove` to run the checks below after the bumps

Equivalent: `node scripts/fix-vulnerabilities.mjs --angular-floor 21 <file>` (see `scripts/fix-vulnerabilities.sh --help`).
3. Repair compile, lint, or test fallout from those bumps only. If an override breaks install or `ng build`, revert that override and leave the package open.
4. Prove.
5. Report each package closed or still open, with from-version and to-version. If Angular's major changed, update the Angular sentence in `AGENTS.md` and `frontend/.agents/skills/news-rater-frontend/SKILL.md` to the version that landed.

`--angular-floor 21` is this repo's policy. `@angular/*` still below 21 moves to the current 21 line. An install already on 22 stays on 22. If `ng` refuses Node 23.3.0, rerun the frontend steps with Node 22.12+ or 20.19+. Leave CI on Node 20.

## Prove

- The script exits 0. Every pasted package is on a version OSV reports clean.
- `cd backend && mvn -q test` when a Maven manifest changed.
- `cd frontend && npm run lint && npm test -- --watch=false && npm run build` when the frontend manifest changed.
- `node scripts/check-dto-contract.mjs`
- If the UI toolchain moved, reinstall Playwright Chromium when `playwright` changed, then run `scripts/control-news-rater` feature `home-list`, then `down`.

## Script

`scripts/fix-vulnerabilities.mjs` parses the paste, reads the lockfile or pom, asks OSV, and picks the highest stable release on a major that OSV reports clean. It starts at `max(installed major, floor)` and steps to the next major when that highest release is still vulnerable. It skips prereleases and keeps Guava's `-jre` suffix. An installed version that is already clean, and not below the Angular floor, is left alone.

Angular is upgraded before transitive overrides, one major at a time (`ng update` 19, then 20, then 21, with `--allow-dirty`), then the matching `@angular-eslint/*` packages. Other direct dependencies keep their pin style. Transitive npm packages get `overrides`. Maven coordinates already declared in the pom get a new `<version>`.
