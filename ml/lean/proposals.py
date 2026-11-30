"""Proposal rows. notAMeasurement is true on every row."""

from __future__ import annotations

from typing import Any

from lean.data import CLASSES, MODEL_VERSION, SIDE, articles_of, seed_catalog_flag

PROPOSAL_KEYS = (
    "domain",
    "proposedBias",
    "side",
    "abstain",
    "confidence",
    "evidence",
    "why",
    "wouldChangeMyMind",
    "alreadyInSeedCatalog",
    "notAMeasurement",
    "modelVersion",
    "threshold",
    "windowStart",
    "windowEnd",
)


def below_threshold(max_probability: float, threshold: float) -> bool:
    return float(max_probability) < float(threshold)


def _base(sample: dict[str, Any], threshold: float, model_version: str) -> dict[str, Any]:
    return {
        "domain": sample["domain"],
        "alreadyInSeedCatalog": seed_catalog_flag(sample),
        "notAMeasurement": True,
        "modelVersion": model_version,
        "threshold": float(threshold),
        "windowStart": sample["windowStart"],
        "windowEnd": sample["windowEnd"],
    }


def abstain_proposal(
    sample: dict[str, Any],
    threshold: float,
    model_version: str = MODEL_VERSION,
) -> dict[str, Any]:
    row = _base(sample, threshold, model_version)
    row.update(
        {
            "proposedBias": None,
            "side": None,
            "abstain": True,
            "confidence": 0.0,
            "evidence": [],
            "why": None,
            "wouldChangeMyMind": None,
        }
    )
    return {key: row[key] for key in PROPOSAL_KEYS}


def supported_proposal(
    sample: dict[str, Any],
    predicted: str,
    confidence: float,
    evidence: list[dict[str, Any]],
    why: str,
    would_change: str | None,
    threshold: float,
    model_version: str = MODEL_VERSION,
) -> dict[str, Any]:
    row = _base(sample, threshold, model_version)
    row.update(
        {
            "proposedBias": predicted,
            "side": SIDE[predicted],
            "abstain": False,
            "confidence": float(confidence),
            "evidence": evidence,
            "why": why,
            "wouldChangeMyMind": would_change,
        }
    )
    ordered = {key: row[key] for key in PROPOSAL_KEYS}
    validate_proposal(ordered, sample)
    return ordered


def validate_proposal(row: dict[str, Any], sample: dict[str, Any] | None = None) -> None:
    if list(row) != list(PROPOSAL_KEYS):
        raise ValueError(f"proposal keys {list(row)} != {list(PROPOSAL_KEYS)}")
    if row["notAMeasurement"] is not True:
        raise ValueError("notAMeasurement must be true")
    if not isinstance(row["alreadyInSeedCatalog"], bool):
        raise ValueError("alreadyInSeedCatalog must be a bool copied from the sample")
    if row["abstain"] is True:
        if row["proposedBias"] is not None or row["side"] is not None:
            raise ValueError("an abstention has null proposedBias and null side")
        if type(row["confidence"]) is not float or row["confidence"] != 0.0:
            raise ValueError("an abstention has confidence 0.0")
        if row["evidence"] != []:
            raise ValueError("an abstention has empty evidence")
        return
    if row["abstain"] is not False:
        raise ValueError("abstain must be a boolean")
    bias = row["proposedBias"]
    if bias not in CLASSES:
        raise ValueError("proposedBias must be one of the five class labels")
    if row["side"] != SIDE[bias]:
        raise ValueError("side does not fold the proposed bias")
    confidence = row["confidence"]
    if type(confidence) is not float or not (0.0 < confidence <= 1.0):
        raise ValueError("supported confidence must be a float in (0, 1]")
    evidence = row["evidence"]
    if not isinstance(evidence, list) or len(evidence) < 2:
        raise ValueError("a supported label needs two evidence headlines")
    seen: set[Any] = set()
    pairs: set[tuple[Any, Any]] | None = None
    if sample is not None:
        pairs = {
            (article.get("articleKey"), article.get("headline"))
            for article in articles_of(sample)
        }
    for item in evidence:
        if list(item) != ["articleKey", "headline"]:
            raise ValueError("evidence items are articleKey and headline")
        if item["articleKey"] in seen:
            raise ValueError("evidence article keys must be distinct")
        seen.add(item["articleKey"])
        if pairs is not None and (item["articleKey"], item["headline"]) not in pairs:
            raise ValueError("evidence headline is not a verbatim snapshot pair")
    if not isinstance(row["why"], str) or not row["why"]:
        raise ValueError("why must list the highest-weight tokens")
    if sample is not None:
        headlines = [article.get("headline") for article in articles_of(sample)]
        if row["wouldChangeMyMind"] not in headlines:
            raise ValueError("wouldChangeMyMind must be a snapshot headline")
