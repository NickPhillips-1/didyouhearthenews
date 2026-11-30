"""Validation abstention threshold. Chosen here, frozen before test metrics."""

from __future__ import annotations

from typing import Any


def accuracy_versus_coverage(y_true: list[str], max_probability: list[float], predicted: list[str]) -> list[dict[str, Any]]:
    """Selective accuracy at each candidate threshold. Validation rows only."""
    n_rows = len(y_true)
    if n_rows == 0:
        return []
    curve: list[dict[str, Any]] = []
    for step in range(20):
        threshold = round(step / 20, 2)
        accepted_flags = [max_probability[i] >= threshold for i in range(n_rows)]
        accepted = sum(accepted_flags)
        if accepted == 0:
            accuracy = None
        else:
            correct = sum(
                1
                for i in range(n_rows)
                if accepted_flags[i] and predicted[i] == y_true[i]
            )
            accuracy = correct / accepted
        curve.append(
            {
                "threshold": threshold,
                "coverage": accepted / n_rows,
                "accuracy": accuracy,
                "accepted": accepted,
                "eligible": n_rows,
            }
        )
    return curve


def choose_threshold(curve: list[dict[str, Any]], baseline_accuracy: float | None) -> float:
    """Lowest threshold whose selective accuracy meets the validation baseline.

    That is the highest-coverage point on the pre-registered bar. When no point
    clears the bar, take the highest selective accuracy, then the higher
    coverage. An empty validation curve freezes 0.5.
    """
    if not curve or all(row["accuracy"] is None for row in curve):
        return 0.5
    bar = 0.0 if baseline_accuracy is None else float(baseline_accuracy)
    meeting = [
        row
        for row in curve
        if row["accuracy"] is not None
        and row["accepted"] > 0
        and float(row["accuracy"]) + 1e-12 >= bar
    ]
    if meeting:
        meeting.sort(key=lambda row: (row["threshold"], -row["coverage"]))
        return float(meeting[0]["threshold"])
    scored = [row for row in curve if row["accuracy"] is not None]
    scored.sort(key=lambda row: (-float(row["accuracy"]), -row["coverage"], row["threshold"]))
    return float(scored[0]["threshold"])
