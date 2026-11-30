"""Domain-grouped partitions. Every window of a domain stays in one split."""

from __future__ import annotations

from typing import Iterable

import numpy as np

from lean.data import SEED

PARTITIONS = ("train", "validation", "test")


def assign_partitions(domains: Iterable[str], seed: int = SEED) -> dict[str, str]:
    """Assign each domain to train, validation, or test before any vectorizer fit.

    The draw is a fixed-seed shuffle of the sorted domain list. Windows are not
    split apart because the key is the domain, not the window.
    """
    unique = sorted({str(domain) for domain in domains if domain})
    if len(unique) < 3:
        raise ValueError(
            "need at least 3 domains so train, validation, and test are all filled; "
            f"got {len(unique)}"
        )
    rng = np.random.RandomState(seed)
    order = list(unique)
    rng.shuffle(order)
    n_domains = len(order)
    n_test = max(1, n_domains // 5)
    n_validation = max(1, n_domains // 5)
    n_train = n_domains - n_test - n_validation
    if n_train < 1:
        n_test = 1
        n_validation = 1
        n_train = n_domains - 2
    if min(n_train, n_validation, n_test) < 1:
        raise ValueError("could not fill train, validation, and test")
    test = order[:n_test]
    validation = order[n_test : n_test + n_validation]
    train = order[n_test + n_validation :]
    if len(train) != n_train:
        raise AssertionError("partition sizes drifted")
    assigned: dict[str, str] = {}
    for domain in train:
        assigned[domain] = "train"
    for domain in validation:
        assigned[domain] = "validation"
    for domain in test:
        assigned[domain] = "test"
    if len(assigned) != len(unique):
        raise AssertionError("a domain landed in more than one partition")
    if set(assigned.values()) != set(PARTITIONS):
        raise AssertionError("a partition was left empty")
    return assigned
