"""Eval report. Fixture runs set measured false and still record the score fields."""

from __future__ import annotations

import re
from collections import defaultdict
from copy import deepcopy
from typing import Any

from sklearn.metrics import confusion_matrix, f1_score, precision_recall_fscore_support

from lean.data import (
    CLASSES,
    CLASS_ORDER,
    INCONCLUSIVE,
    LEFT_GROUP,
    RIGHT_GROUP,
    fixture_run,
    index_labels,
    ineligible,
    label_name,
    lookup_label,
    sample_id,
)

_CAPITAL = re.compile(r"\b[A-Z][A-Za-z]{3,}\b")


def error_kind(true_label: str, predicted: str) -> str:
    """Cross-spectrum is a left-group label predicted as right-group, or the reverse.

    Adjacent is one step on LEFT, LEAN_LEFT, CENTER, LEAN_RIGHT, RIGHT.
    The two checks do not overlap on that order.
    """
    if true_label == predicted:
        return "correct"
    cross = (true_label in LEFT_GROUP and predicted in RIGHT_GROUP) or (
        true_label in RIGHT_GROUP and predicted in LEFT_GROUP
    )
    if cross:
        return "cross"
    if abs(CLASS_ORDER[true_label] - CLASS_ORDER[predicted]) == 1:
        return "adjacent"
    return "other"


def event_tokens(samples: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Capitalized tokens shared by exactly two domains. Ordinary words in every domain drop out."""
    domains_for: dict[str, set[str]] = defaultdict(set)
    surface: dict[str, str] = {}
    for sample in samples:
        domain = str(sample.get("domain") or "")
        seen: set[str] = set()
        for article in sample.get("articles") or []:
            for match in _CAPITAL.findall(str(article.get("headline") or "")):
                key = match.casefold()
                seen.add(key)
                surface.setdefault(key, match)
        for key in seen:
            domains_for[key].add(domain)
    found = []
    for key, domains in domains_for.items():
        if len(domains) == 2:
            found.append({"token": surface[key], "domains": sorted(domains)})
    found.sort(key=lambda row: row["token"])
    return found


def event_diagnostic(samples: list[dict[str, Any]], bundle: dict[str, Any] | None) -> Any:
    """Wording ablation on fixture samples. Ordinary samples have no event key, so the value is unavailable."""
    if not any(bool(sample.get("fixture")) for sample in samples):
        return "unavailable"
    from lean.infer import propose_all

    pairs = []
    moved_any = False
    for token_row in event_tokens(samples):
        token = token_row["token"]
        pattern = re.compile(rf"\b{re.escape(token)}\b", re.IGNORECASE)
        pair_samples = []
        for sample in samples:
            headlines = [str(article.get("headline") or "") for article in sample.get("articles") or []]
            if any(pattern.search(headline) for headline in headlines):
                pair_samples.append(sample)
        if not pair_samples or bundle is None:
            pairs.append(
                {
                    "token": token,
                    "domains": token_row["domains"],
                    "predictionMoved": False,
                    "originalProposedBias": [],
                    "ablatedProposedBias": [],
                }
            )
            continue
        original = propose_all(bundle, pair_samples)
        ablated_samples = []
        for sample in pair_samples:
            clone = deepcopy(sample)
            for article in clone.get("articles") or []:
                article["headline"] = pattern.sub("Topic", str(article.get("headline") or ""))
            ablated_samples.append(clone)
        ablated = propose_all(bundle, ablated_samples)
        moved = any(
            left["proposedBias"] != right["proposedBias"] or left["abstain"] != right["abstain"]
            for left, right in zip(original, ablated)
        )
        moved_any = moved_any or moved
        pairs.append(
            {
                "token": token,
                "domains": token_row["domains"],
                "fixtureOnly": True,
                "predictionMoved": moved,
                "originalProposedBias": [row["proposedBias"] for row in original],
                "ablatedProposedBias": [row["proposedBias"] for row in ablated],
            }
        )
    return {
        "fixtureOnly": True,
        "kind": "wording-ablation",
        "predictionMoved": moved_any,
        "pairs": pairs,
    }


def _measured(
    samples: list[dict[str, Any]],
    labels: list[dict[str, Any]],
    test_rows: list[tuple[dict[str, Any], dict[str, Any], dict[str, Any] | None]],
) -> tuple[bool, str | None]:
    if fixture_run(samples, labels):
        return False, "fixture"
    if not test_rows:
        return False, "no-test-samples"
    allowed = set(CLASSES) | {INCONCLUSIVE}
    for _sample, _proposal, label_row in test_rows:
        if label_row is None or label_row.get("fixture") is not False:
            return False, "fixture"
        if label_name(label_row) not in allowed:
            return False, "test-label-not-human"
    return True, None


def build_report(
    samples: list[dict[str, Any]],
    labels: list[dict[str, Any]],
    proposals: list[dict[str, Any]],
    partitions: dict[str, str],
    dropped: list[dict[str, Any]],
    *,
    threshold: float,
    model_version: str,
    majority_class: str,
    accuracy_versus_coverage: list[dict[str, Any]],
    diagnostic: Any,
) -> dict[str, Any]:
    by_code, by_window = index_labels(labels)
    dropped_ids = {str(row["sampleCode"]) for row in dropped}
    test_rows: list[tuple[dict[str, Any], dict[str, Any], dict[str, Any] | None]] = []
    for sample, proposal in zip(samples, proposals):
        if partitions.get(sample["domain"]) != "test":
            continue
        if sample_id(sample) in dropped_ids:
            continue
        test_rows.append((sample, proposal, lookup_label(sample, by_code, by_window)))

    eligible_rows = [row for row in test_rows if not ineligible(row[0])]
    accepted_rows = [row for row in eligible_rows if row[1]["abstain"] is False]
    class_rows = [
        (label_name(label_row), proposal["proposedBias"])
        for _sample, proposal, label_row in accepted_rows
        if label_name(label_row) in CLASSES
    ]
    if class_rows:
        y_true = [truth for truth, _pred in class_rows]
        y_pred = [pred for _truth, pred in class_rows]
        precision, recall, _, _ = precision_recall_fscore_support(
            y_true,
            y_pred,
            labels=list(CLASSES),
            average=None,
            zero_division=0,
        )
        per_class = {
            name: {"precision": float(precision[index]), "recall": float(recall[index])}
            for index, name in enumerate(CLASSES)
        }
        macro_f1 = float(
            f1_score(y_true, y_pred, labels=list(CLASSES), average="macro", zero_division=0)
        )
        matrix = confusion_matrix(y_true, y_pred, labels=list(CLASSES)).tolist()
        matrix = [[int(value) for value in row] for row in matrix]
        accuracy = sum(1 for truth, pred in class_rows if truth == pred) / len(class_rows)
        cross = adjacent = other = 0
        for truth, pred in class_rows:
            kind = error_kind(str(truth), str(pred))
            if kind == "cross":
                cross += 1
            elif kind == "adjacent":
                adjacent += 1
            elif kind == "other":
                other += 1
    else:
        per_class = {name: {"precision": None, "recall": None} for name in CLASSES}
        macro_f1 = None
        matrix = [[0 for _ in CLASSES] for _ in CLASSES]
        accuracy = None
        cross = adjacent = other = 0

    baseline_truth = [
        name
        for _sample, _proposal, label_row in eligible_rows
        if (name := label_name(label_row)) in CLASSES
    ]
    if baseline_truth:
        baseline_f1 = float(
            f1_score(
                baseline_truth,
                [majority_class] * len(baseline_truth),
                labels=list(CLASSES),
                average="macro",
                zero_division=0,
            )
        )
    else:
        baseline_f1 = None

    inconclusive_rows = [row for row in test_rows if label_name(row[2]) == INCONCLUSIVE]
    abstained = sum(1 for _sample, proposal, _label in inconclusive_rows if proposal["abstain"] is True)
    if inconclusive_rows:
        inconclusive = {
            "labels": len(inconclusive_rows),
            "abstained": abstained,
            "rate": abstained / len(inconclusive_rows),
        }
    else:
        inconclusive = {"labels": 0, "abstained": 0, "rate": None}

    measured, reason = _measured(samples, labels, test_rows)
    return {
        "measured": measured,
        "reason": reason,
        "trainedOnFixtures": fixture_run(samples, labels),
        "modelVersion": model_version,
        "threshold": threshold,
        "countScope": "test-after-leakage-drop",
        "sampleCount": len(test_rows),
        "outletCount": len({sample["domain"] for sample, _proposal, _label in test_rows}),
        "perClass": per_class,
        "macroF1": macro_f1,
        "confusionMatrix": {"labels": list(CLASSES), "matrix": matrix},
        "crossSpectrumReversals": cross,
        "adjacentClassErrors": adjacent,
        "otherClassErrors": other,
        "accepted": len(accepted_rows),
        "eligible": len(eligible_rows),
        "accuracyAmongAccepted": accuracy,
        "inconclusiveAbstention": inconclusive,
        "majorityBaselineMacroF1": baseline_f1,
        "reviewerAgreement": {
            "pairAgreement": None,
            "cohensKappa": None,
            "adjudicated": None,
        },
        "accuracyVersusCoverage": accuracy_versus_coverage,
        "droppedKeys": dropped,
        "eventDiagnostic": diagnostic,
    }
