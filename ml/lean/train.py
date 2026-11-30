"""Fit TF-IDF and L2 logistic regression. Freeze the validation threshold. Do not score test."""

from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

from sklearn.dummy import DummyClassifier
from sklearn.linear_model import LogisticRegression

from lean.bundle import (
    BASELINE_NAME,
    CLASSIFIER_NAME,
    LABELS_NAME,
    MANIFEST_NAME,
    SAMPLES_NAME,
    THRESHOLD_NAME,
    VECTORIZER_NAME,
    save_pickle,
)
from lean.data import (
    CLASSES,
    INCONCLUSIVE,
    MODEL_VERSION,
    SEED,
    fixture_run,
    index_labels,
    ineligible,
    label_name,
    lookup_label,
    read_jsonl,
    sample_id,
    write_json,
)
from lean.leakage import dropped_sample_ids, find_dropped_keys
from lean.split import assign_partitions
from lean.threshold import accuracy_versus_coverage, choose_threshold
from lean.vectors import aligned_proba, averaged_matrix, fit_vectorizer

# Short windows and a repeated training label make C=1 put almost all mass on
# the intercept. C=10 keeps the L2 multinomial fit, with enough weight on the
# headline tokens that a held-out window can follow its own wording.
C_STRENGTH = 10.0


def train(samples_path: Path, labels_path: Path, out_dir: Path) -> int:
    samples = read_jsonl(samples_path)
    if not labels_path.is_file() or not labels_path.read_text(encoding="utf-8").strip():
        print("labels are missing; not fitting a score", file=sys.stderr)
        return 2
    labels = read_jsonl(labels_path)
    if not labels:
        print("labels are missing; not fitting a score", file=sys.stderr)
        return 2
    if any(not sample.get("domain") for sample in samples):
        raise ValueError("every sample needs a domain")

    by_code, by_window = index_labels(labels)
    partitions = assign_partitions((sample["domain"] for sample in samples), seed=SEED)
    dropped = find_dropped_keys(samples, partitions)
    dropped_ids = dropped_sample_ids(dropped)

    supervised: list[tuple[dict, str]] = []
    for sample in samples:
        if partitions[sample["domain"]] != "train":
            continue
        if ineligible(sample):
            continue
        if sample_id(sample) in dropped_ids:
            continue
        label = label_name(lookup_label(sample, by_code, by_window))
        if label is None or label == INCONCLUSIVE:
            continue
        if label not in CLASSES:
            print(f"unknown label {label} on {sample_id(sample)}", file=sys.stderr)
            return 2
        supervised.append((sample, label))
    if not supervised:
        print("no eligible class-labeled training windows", file=sys.stderr)
        return 2

    # Headlines only, and only from the supervised training windows.
    vectorizer = fit_vectorizer([sample for sample, _ in supervised])
    matrix = averaged_matrix(vectorizer, [sample for sample, _ in supervised])
    y_train = [label for _, label in supervised]
    classifier = LogisticRegression(
        C=C_STRENGTH,
        l1_ratio=0,
        solver="lbfgs",
        max_iter=4000,
        random_state=SEED,
    )
    classifier.fit(matrix, y_train)
    baseline = DummyClassifier(strategy="most_frequent", random_state=SEED)
    baseline.fit(matrix, y_train)
    majority = str(baseline.predict(matrix[:1])[0])

    val_samples: list[dict] = []
    val_y: list[str] = []
    for sample in samples:
        if partitions[sample["domain"]] != "validation":
            continue
        if sample_id(sample) in dropped_ids:
            continue
        if ineligible(sample):
            continue
        label = label_name(lookup_label(sample, by_code, by_window))
        if label not in CLASSES:
            continue
        val_samples.append(sample)
        val_y.append(label)

    if val_samples:
        val_matrix = averaged_matrix(vectorizer, val_samples)
        val_proba = aligned_proba(classifier, val_matrix)
        max_probability = [float(value) for value in val_proba.max(axis=1)]
        predicted = [CLASSES[int(index)] for index in val_proba.argmax(axis=1)]
        curve = accuracy_versus_coverage(val_y, max_probability, predicted)
        baseline_hits = sum(1 for truth in val_y if truth == majority)
        baseline_accuracy = baseline_hits / len(val_y)
    else:
        curve = []
        baseline_accuracy = None
    threshold = choose_threshold(curve, baseline_accuracy)

    out_dir.mkdir(parents=True, exist_ok=True)
    # Freeze the validation threshold before any test metric is computed.
    # This command does not score the test partition.
    write_json(
        out_dir / THRESHOLD_NAME,
        {
            "threshold": threshold,
            "rule": (
                "lowest validation threshold whose selective accuracy meets or exceeds "
                "the validation majority-baseline accuracy"
            ),
            "chosenOn": "validation",
            "modelVersion": MODEL_VERSION,
            "validationBaselineAccuracy": baseline_accuracy,
            "accuracyVersusCoverage": curve,
        },
    )
    save_pickle(out_dir / VECTORIZER_NAME, vectorizer)
    save_pickle(out_dir / CLASSIFIER_NAME, classifier)
    save_pickle(out_dir / BASELINE_NAME, baseline)
    write_json(
        out_dir / MANIFEST_NAME,
        {
            "modelVersion": MODEL_VERSION,
            "seed": SEED,
            "classes": list(CLASSES),
            "partitions": partitions,
            "features": "headline-tokens-only",
            "tfidfDocuments": "eligible-class-labeled-train-windows",
            "vectorizer": "tfidf-per-headline-then-mean",
            "classifier": "l2-multinomial-logistic-regression",
            "baseline": "majority-class",
            "probabilities": "predict_proba",
            "majorityClass": majority,
            "trainedOnFixtures": fixture_run(samples, labels),
            "C": C_STRENGTH,
            "l1Ratio": 0,
        },
    )
    shutil.copyfile(samples_path, out_dir / SAMPLES_NAME)
    shutil.copyfile(labels_path, out_dir / LABELS_NAME)
    # The documented infer command reads this sibling of the model directory.
    shutil.copyfile(samples_path, out_dir.parent / "samples.jsonl")
    print(
        f"wrote {out_dir} threshold={threshold:.2f} version={MODEL_VERSION}",
        file=sys.stdout,
    )
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="lean.train")
    parser.add_argument("--samples", required=True, type=Path)
    parser.add_argument("--labels", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        return train(args.samples, args.labels, args.out)
    except (OSError, ValueError) as exc:
        print(str(exc), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
