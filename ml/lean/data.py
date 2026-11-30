"""Sample and label JSONL for the lean train/eval contract."""

from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
from typing import Any, Iterable

import numpy as np

CLASSES: tuple[str, ...] = ("LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT")
CLASS_ORDER = {name: index for index, name in enumerate(CLASSES)}
INCONCLUSIVE = "INCONCLUSIVE"
SIDE = {
    "LEFT": "LEFT",
    "LEAN_LEFT": "LEFT",
    "CENTER": "CENTER",
    "LEAN_RIGHT": "RIGHT",
    "RIGHT": "RIGHT",
}
LEFT_GROUP = frozenset({"LEFT", "LEAN_LEFT"})
RIGHT_GROUP = frozenset({"LEAN_RIGHT", "RIGHT"})
SEED = 768886
MODEL_VERSION = "lean-window-tfidf-l2-1"
MIN_HEADLINES = 8
MIN_DATES = 2


def headline_hash(text: str) -> str:
    """SHA-256 hex of the headline UTF-8 bytes."""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    if not path.is_file():
        raise FileNotFoundError(path)
    rows: list[dict[str, Any]] = []
    for line_no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        if not line.strip():
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError as exc:
            raise ValueError(f"{path}:{line_no}: {exc}") from exc
        if not isinstance(obj, dict):
            raise ValueError(f"{path}:{line_no}: expected a JSON object")
        rows.append(obj)
    return rows


def json_ready(value: Any) -> Any:
    if value is None or isinstance(value, (str, bool, int)):
        return value
    if isinstance(value, float):
        if not math.isfinite(value):
            raise ValueError("refusing a non-finite number")
        return value
    if isinstance(value, dict):
        return {str(key): json_ready(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [json_ready(item) for item in value]
    if isinstance(value, np.ndarray):
        return json_ready(value.tolist())
    if isinstance(value, np.generic):
        return json_ready(value.item())
    raise TypeError(f"cannot serialize {type(value)!r}")


def write_json(path: Path, payload: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(json_ready(payload), indent=2, allow_nan=False) + "\n"
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(text, encoding="utf-8")
    temporary.replace(path)


def write_jsonl(path: Path, rows: Iterable[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    lines = [
        json.dumps(json_ready(row), ensure_ascii=False, allow_nan=False) for row in rows
    ]
    text = ("\n".join(lines) + "\n") if lines else ""
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(text, encoding="utf-8")
    temporary.replace(path)


def sample_id(sample: dict[str, Any]) -> str:
    code = sample.get("sampleCode")
    if code:
        return str(code)
    return f"{sample.get('domain')}|{sample.get('windowStart')}|{sample.get('windowEnd')}"


def articles_of(sample: dict[str, Any]) -> list[dict[str, Any]]:
    articles = sample.get("articles") or []
    if not isinstance(articles, list):
        raise ValueError(f"{sample_id(sample)}: articles must be a list")
    return articles


def distinct_dates(sample: dict[str, Any]) -> set[str]:
    dates: set[str] = set()
    for article in articles_of(sample):
        day = article.get("publishedDateKey")
        if day:
            dates.add(str(day))
    return dates


def _headline_text(article: dict[str, Any]) -> str | None:
    headline = article.get("headline")
    if isinstance(headline, str) and headline.strip():
        return headline
    return None


def ineligible(sample: dict[str, Any]) -> bool:
    """Abstain before scoring when the window is too thin or headline text is missing.

    A sample is ineligible below 8 headlines or below 2 published dates. Headline
    text that is absent on an article row abstains before any class probability.
    """
    if sample.get("eligible") is False:
        return True
    articles = articles_of(sample)
    if any(_headline_text(article) is None for article in articles):
        return True
    if len(articles) < MIN_HEADLINES:
        return True
    if len(distinct_dates(sample)) < MIN_DATES:
        return True
    return False


def index_labels(
    labels: list[dict[str, Any]],
) -> tuple[dict[str, dict[str, Any]], dict[tuple[str, str, str], dict[str, Any]]]:
    by_code: dict[str, dict[str, Any]] = {}
    by_window: dict[tuple[str, str, str], dict[str, Any]] = {}
    for row in labels:
        code = row.get("sampleCode")
        if code:
            by_code[str(code)] = row
        domain, start, end = row.get("domain"), row.get("windowStart"), row.get("windowEnd")
        if domain and start and end:
            by_window[(str(domain), str(start), str(end))] = row
    return by_code, by_window


def lookup_label(
    sample: dict[str, Any],
    by_code: dict[str, dict[str, Any]],
    by_window: dict[tuple[str, str, str], dict[str, Any]],
) -> dict[str, Any] | None:
    code = sample.get("sampleCode")
    if code and str(code) in by_code:
        return by_code[str(code)]
    key = (
        str(sample.get("domain")),
        str(sample.get("windowStart")),
        str(sample.get("windowEnd")),
    )
    return by_window.get(key)


def label_name(row: dict[str, Any] | None) -> str | None:
    if row is None:
        return None
    name = row.get("label")
    if name is None:
        return None
    return str(name)


def seed_catalog_flag(sample: dict[str, Any]) -> bool:
    flag = sample.get("alreadyInSeedCatalog")
    if not isinstance(flag, bool):
        raise ValueError(
            f"{sample_id(sample)}: alreadyInSeedCatalog must be the boolean on the sample"
        )
    return flag


def fixture_run(samples: list[dict[str, Any]], labels: list[dict[str, Any]]) -> bool:
    if any(bool(sample.get("fixture")) for sample in samples):
        return True
    return any(bool(row.get("fixture")) for row in labels)
