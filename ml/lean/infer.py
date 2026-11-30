"""Score a sample snapshot with a frozen model. Abstain on ineligible windows and low probability."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Any

from lean.bundle import load_bundle
from lean.data import (
    CLASSES,
    MODEL_VERSION,
    articles_of,
    ineligible,
    read_jsonl,
    write_jsonl,
)
from lean.proposals import abstain_proposal, below_threshold, supported_proposal, validate_proposal
from lean.vectors import (
    aligned_proba,
    averaged_matrix,
    evidence_for,
    opposing_headline,
    top_tokens,
    why_text,
)


def propose_all(bundle: dict[str, Any], samples: list[dict[str, Any]]) -> list[dict[str, Any]]:
    vectorizer = bundle["vectorizer"]
    classifier = bundle["classifier"]
    threshold = float(bundle["threshold"])
    model_version = str(bundle.get("modelVersion") or MODEL_VERSION)
    proposals: list[dict[str, Any] | None] = [None] * len(samples)
    eligible_index: list[int] = []
    for index, sample in enumerate(samples):
        if ineligible(sample):
            proposals[index] = abstain_proposal(sample, threshold, model_version)
        else:
            eligible_index.append(index)
    if eligible_index:
        subset = [samples[index] for index in eligible_index]
        matrix = averaged_matrix(vectorizer, subset)
        proba = aligned_proba(classifier, matrix)
        for row, index in enumerate(eligible_index):
            sample = samples[index]
            max_probability = float(proba[row].max()) if proba.shape[1] else 0.0
            predicted = CLASSES[int(proba[row].argmax())] if proba.shape[1] else CLASSES[0]
            if below_threshold(max_probability, threshold):
                proposals[index] = abstain_proposal(sample, threshold, model_version)
                continue
            articles = articles_of(sample)
            evidence = evidence_for(vectorizer, classifier, articles, predicted, k=2)
            if len(evidence) < 2:
                proposals[index] = abstain_proposal(sample, threshold, model_version)
                continue
            tokens = top_tokens(vectorizer, classifier, matrix[row], predicted)
            mind = opposing_headline(vectorizer, classifier, articles, predicted)
            proposals[index] = supported_proposal(
                sample,
                predicted,
                max_probability,
                evidence,
                why_text(tokens),
                mind,
                threshold,
                model_version,
            )
    finished: list[dict[str, Any]] = []
    for sample, proposal in zip(samples, proposals):
        if proposal is None:
            raise RuntimeError("a sample produced no proposal")
        validate_proposal(proposal, sample)
        finished.append(proposal)
    return finished


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="lean.infer")
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--samples", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        bundle = load_bundle(args.model, require_labels=False)
        samples = read_jsonl(args.samples)
        proposals = propose_all(bundle, samples)
        write_jsonl(args.out, proposals)
    except (OSError, ValueError) as exc:
        print(str(exc), file=sys.stderr)
        return 2
    print(f"wrote {args.out} rows={len(proposals)}", file=sys.stdout)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
