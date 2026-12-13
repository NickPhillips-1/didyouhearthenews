#!/usr/bin/env bash
# Apply fixes for a pasted GitHub dependency-alert list.
# See .cursor/skills/fix-vulnerabilities/SKILL.md.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANGULAR_FLOOR=21
DRY_RUN=false
PROVE=false
FILE=""

usage() {
  cat <<'EOF'
Usage: scripts/fix-vulnerabilities.sh [options] [paste-file]

Parse a GitHub dependency-alert paste, bump or override vulnerable packages,
and reinstall lockfiles. With no paste-file, reads the paste from stdin.

Options:
  --dry-run              Plan only; do not change manifests.
  --prove                After applying, run the repo checks from the skill.
  --angular-floor N      Minimum @angular/* major (default: 21).
  -h, --help             Show this help.

Examples:
  pbpaste | scripts/fix-vulnerabilities.sh --dry-run
  scripts/fix-vulnerabilities.sh --dry-run /tmp/alerts.txt
  scripts/fix-vulnerabilities.sh --prove alerts.txt
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift ;;
    --prove) PROVE=true; shift ;;
    --angular-floor)
      ANGULAR_FLOOR="${2:?--angular-floor needs a number}"
      shift 2
      ;;
    -h | --help)
      usage
      exit 0
      ;;
    --) shift; break ;;
    -*)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
    *)
      if [[ -n "$FILE" ]]; then
        echo "Pass one paste file, or pipe the paste on stdin." >&2
        exit 1
      fi
      FILE="$1"
      shift
      ;;
  esac
done

if [[ $# -gt 0 ]]; then
  echo "Unexpected argument: $1" >&2
  usage >&2
  exit 1
fi

TMP=""
cleanup() {
  if [[ -n "$TMP" ]]; then
    rm -f "$TMP"
  fi
}
trap cleanup EXIT

ARGS=(--angular-floor "$ANGULAR_FLOOR")
if $DRY_RUN; then
  ARGS+=(--dry-run)
fi

if [[ -z "$FILE" ]]; then
  if [[ -t 0 ]]; then
    usage >&2
    exit 1
  fi
  TMP="$(mktemp "${TMPDIR:-/tmp}/fix-vulnerabilities.XXXXXX")"
  cat >"$TMP"
  FILE="$TMP"
fi

if [[ ! -f "$FILE" ]]; then
  echo "Paste file not found: $FILE" >&2
  exit 1
fi

node "$ROOT/scripts/fix-vulnerabilities.mjs" "${ARGS[@]}" "$FILE"

if $PROVE && ! $DRY_RUN; then
  CHANGED="$(git -C "$ROOT" diff --name-only HEAD; git -C "$ROOT" diff --cached --name-only HEAD)"
  CHANGED="$(printf '%s\n' "$CHANGED" | sed '/^$/d' | sort -u)"
  if echo "$CHANGED" | grep -qE '(^|/)pom\.xml$'; then
    echo "==> backend tests (Maven manifest changed)"
    (cd "$ROOT/backend" && mvn -q test)
  fi
  if echo "$CHANGED" | grep -qE 'frontend/package(-lock)?\.json'; then
    echo "==> frontend lint, test, build"
    (cd "$ROOT/frontend" && npm run lint && npm test -- --watch=false && npm run build)
  fi
  echo "==> DTO contract"
  node "$ROOT/scripts/check-dto-contract.mjs"
fi