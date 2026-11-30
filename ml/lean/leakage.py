"""Cross-partition headline leakage. The train copy stays; val and test copies drop."""

from __future__ import annotations

import re
from collections import defaultdict
from typing import Any

from lean.data import articles_of, sample_id

_WHITESPACE = re.compile(r"\s+")
_RANK = {"train": 0, "validation": 1, "test": 2}


def normalize_headline(text: str) -> str:
    """Case-fold and collapse whitespace. Punctuation stays so equality is textual."""
    return _WHITESPACE.sub(" ", (text or "").casefold()).strip()


def find_dropped_keys(
    samples: list[dict[str, Any]],
    partitions: dict[str, str],
) -> list[dict[str, Any]]:
    """List val/test article keys that repeat a headline across partitions.

    A collision is normalized headline equality or an equal headlineHash on
    articles whose domains sit in different partitions. The earliest partition
    keeps its copy (train, then validation, then test). Later copies are the
    leaked ones and are listed here. Callers drop those whole samples from
    metrics.
    """
    indexed: list[dict[str, Any]] = []
    for sample in samples:
        domain = str(sample.get("domain") or "")
        try:
            partition = partitions[domain]
        except KeyError as exc:
            raise ValueError(f"no partition for {domain}") from exc
        if partition not in _RANK:
            raise ValueError(f"unknown partition {partition}")
        code = sample_id(sample)
        for article in articles_of(sample):
            indexed.append(
                {
                    "sampleCode": code,
                    "domain": domain,
                    "partition": partition,
                    "articleKey": article.get("articleKey"),
                    "norm": normalize_headline(str(article.get("headline") or "")),
                    "headlineHash": article.get("headlineHash") or "",
                }
            )

    marked: dict[tuple[str, Any], dict[str, Any]] = {}

    def mark(item: dict[str, Any], reason: str) -> None:
        key = (item["sampleCode"], item["articleKey"])
        entry = marked.setdefault(key, {"item": item, "reasons": set()})
        entry["reasons"].add(reason)

    def consider(group: list[dict[str, Any]], reason: str) -> None:
        if len(group) < 2:
            return
        if len({item["domain"] for item in group}) < 2:
            return
        if len({item["partition"] for item in group}) < 2:
            return
        keeper = min(_RANK[item["partition"]] for item in group)
        for item in group:
            if _RANK[item["partition"]] > keeper:
                mark(item, reason)

    by_norm: dict[str, list[dict[str, Any]]] = defaultdict(list)
    by_hash: dict[str, list[dict[str, Any]]] = defaultdict(list)
    for item in indexed:
        if item["norm"]:
            by_norm[item["norm"]].append(item)
        if item["headlineHash"]:
            by_hash[item["headlineHash"]].append(item)
    for group in by_norm.values():
        consider(group, "normalizedHeadline")
    for group in by_hash.values():
        consider(group, "headlineHash")

    dropped: list[dict[str, Any]] = []
    for entry in marked.values():
        item = entry["item"]
        reasons = "+".join(sorted(entry["reasons"]))
        dropped.append(
            {
                "key": f"{item['sampleCode']}:{item['articleKey']}",
                "sampleCode": item["sampleCode"],
                "articleKey": item["articleKey"],
                "domain": item["domain"],
                "partition": item["partition"],
                "reason": reasons,
            }
        )
    dropped.sort(key=lambda row: row["key"])
    return dropped


def dropped_sample_ids(dropped: list[dict[str, Any]]) -> set[str]:
    return {str(row["sampleCode"]) for row in dropped}
