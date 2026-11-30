"""Score the frozen test partition. Refuse to invent accuracy when labels are missing."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from lean.bundle import MissingLabels, load_bundle
from lean.data import index_labels, lookup_label, sample_id, write_json
from lean.infer import propose_all
from lean.leakage import dropped_sample_ids, find_dropped_keys
from lean.report import build_report, event_diagnostic


def evaluate(model_dir: Path, report_path: Path) -> int:
    try:
        bundle = load_bundle(model_dir, require_labels=True)
    except MissingLabels:
        print("labels are missing; not writing a score", file=sys.stderr)
        return 2
    samples = bundle["samples"]
    labels = bundle["labels"]
    partitions = bundle["partitions"]
    dropped = find_dropped_keys(samples, partitions)
    dropped_ids = dropped_sample_ids(dropped)
    by_code, by_window = index_labels(labels)
    missing = [
        sample_id(sample)
        for sample in samples
        if partitions.get(sample["domain"]) == "test"
        and sample_id(sample) not in dropped_ids
        and lookup_label(sample, by_code, by_window) is None
    ]
    if missing:
        print("labels are missing; not writing a score", file=sys.stderr)
        return 2
    # Threshold is already frozen in threshold.json. Test metrics start here.
    proposals = propose_all(bundle, samples)
    diagnostic = event_diagnostic(samples, bundle)
    report = build_report(
        samples,
        labels,
        proposals,
        partitions,
        dropped,
        threshold=float(bundle["threshold"]),
        model_version=bundle["modelVersion"],
        majority_class=bundle["majorityClass"],
        accuracy_versus_coverage=list(bundle["thresholdDoc"].get("accuracyVersusCoverage") or []),
        diagnostic=diagnostic,
    )
    write_json(report_path, report)
    print(f"wrote {report_path} measured={str(report['measured']).lower()}", file=sys.stdout)
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="lean.eval")
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--report", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        return evaluate(args.model, args.report)
    except (OSError, ValueError) as exc:
        print(str(exc), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
