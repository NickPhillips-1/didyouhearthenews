"""Model directory: frozen threshold, vectorizer, classifier, and the sample snapshot."""

from __future__ import annotations

import json
import pickle
from pathlib import Path
from typing import Any

from lean.data import read_jsonl

VECTORIZER_NAME = "vectorizer.pkl"
CLASSIFIER_NAME = "classifier.pkl"
BASELINE_NAME = "baseline.pkl"
THRESHOLD_NAME = "threshold.json"
MANIFEST_NAME = "manifest.json"
SAMPLES_NAME = "samples.jsonl"
LABELS_NAME = "labels.jsonl"


class MissingLabels(Exception):
    """Eval must exit before it writes a score."""


def save_pickle(path: Path, payload: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    with temporary.open("wb") as handle:
        pickle.dump(payload, handle, protocol=pickle.HIGHEST_PROTOCOL)
    temporary.replace(path)


def load_pickle(path: Path) -> Any:
    with path.open("rb") as handle:
        return pickle.load(handle)


def load_bundle(model_dir: Path, *, require_labels: bool) -> dict[str, Any]:
    manifest_path = model_dir / MANIFEST_NAME
    threshold_path = model_dir / THRESHOLD_NAME
    if not manifest_path.is_file() or not threshold_path.is_file():
        raise FileNotFoundError(f"model directory is incomplete: {model_dir}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    threshold_doc = json.loads(threshold_path.read_text(encoding="utf-8"))
    samples = read_jsonl(model_dir / SAMPLES_NAME)
    labels_path = model_dir / LABELS_NAME
    labels: list[dict[str, Any]] | None
    if require_labels:
        if not labels_path.is_file() or not labels_path.read_text(encoding="utf-8").strip():
            raise MissingLabels()
        labels = read_jsonl(labels_path)
        if not labels:
            raise MissingLabels()
    elif labels_path.is_file() and labels_path.read_text(encoding="utf-8").strip():
        labels = read_jsonl(labels_path)
    else:
        labels = None
    return {
        "vectorizer": load_pickle(model_dir / VECTORIZER_NAME),
        "classifier": load_pickle(model_dir / CLASSIFIER_NAME),
        "baseline": load_pickle(model_dir / BASELINE_NAME),
        "threshold": float(threshold_doc["threshold"]),
        "thresholdDoc": threshold_doc,
        "manifest": manifest,
        "samples": samples,
        "labels": labels,
        "modelVersion": manifest["modelVersion"],
        "partitions": manifest["partitions"],
        "majorityClass": manifest["majorityClass"],
        "modelDir": model_dir,
    }
