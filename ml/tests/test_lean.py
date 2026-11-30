"""Train/eval checks for the fixture lean pipeline."""

from __future__ import annotations

import json
import shutil
import tempfile
import unittest
from collections import Counter
from pathlib import Path

import lean.eval as eval_mod
from lean.bundle import load_bundle
from lean.data import (
    CLASSES,
    SIDE,
    ineligible,
    index_labels,
    label_name,
    lookup_label,
    read_jsonl,
)
from lean.infer import propose_all
from lean.leakage import find_dropped_keys
from lean.proposals import PROPOSAL_KEYS
from lean.report import build_report, error_kind, event_diagnostic, event_tokens
from lean.split import assign_partitions
from lean.threshold import choose_threshold
from lean.train import main as train_main

ML_ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ML_ROOT / "fixtures"


def _article(key: int, headline: str, day: str, digest: str) -> dict:
    return {
        "articleKey": key,
        "headline": headline,
        "publishedAt": f"{day}T15:00:00Z",
        "publishedDateKey": day,
        "headlineHash": digest,
    }


def _window(domain: str, code: str, articles: list[dict], *, fixture: bool = False) -> dict:
    days = sorted({article["publishedDateKey"] for article in articles})
    return {
        "domain": domain,
        "windowStart": days[0],
        "windowEnd": days[-1],
        "eligible": True,
        "headlineCount": len(articles),
        "dateCount": len(days),
        "largestEventShare": None,
        "selectionAssessed": False,
        "alreadyInSeedCatalog": False,
        "fixture": fixture,
        "sampleCode": code,
        "publisherCode": "fxpub",
        "articles": articles,
    }


def _eligible(domain: str, code: str, *, fixture: bool = False) -> dict:
    articles = []
    for index in range(8):
        day = "2024-04-01" if index < 4 else "2024-04-02"
        articles.append(_article(index, f"Headline {code} number {index}.", day, f"hash-{code}-{index}"))
    return _window(domain, code, articles, fixture=fixture)


class SplitAndLeakageTest(unittest.TestCase):
    def test_domains_stay_in_one_partition(self) -> None:
        domains = [f"d{index}.example" for index in range(10)]
        windows = []
        for domain in domains:
            for month in (1, 2):
                windows.append(
                    {
                        "domain": domain,
                        "windowStart": f"2024-0{month}-01",
                        "windowEnd": f"2024-0{month}-02",
                    }
                )
        first = assign_partitions(domains)
        self.assertEqual(first, assign_partitions(domains))
        self.assertEqual(set(first), set(domains))
        self.assertEqual(set(first.values()), {"train", "validation", "test"})
        counts = Counter(first.values())
        self.assertEqual(counts["train"], 6)
        self.assertEqual(counts["validation"], 2)
        self.assertEqual(counts["test"], 2)
        groups = {name: {domain for domain, part in first.items() if part == name} for name in counts}
        self.assertTrue(groups["train"].isdisjoint(groups["validation"]))
        self.assertTrue(groups["train"].isdisjoint(groups["test"]))
        self.assertTrue(groups["validation"].isdisjoint(groups["test"]))
        for domain in domains:
            found = {first[row["domain"]] for row in windows if row["domain"] == domain}
            self.assertEqual(found, {first[domain]})

    def test_fewer_than_three_domains_is_rejected(self) -> None:
        with self.assertRaises(ValueError):
            assign_partitions(["one.example", "two.example"])

    def test_hash_collision_drops_the_later_copy(self) -> None:
        train = _window(
            "train.example",
            "keep",
            [_article(1, "Desk copy stays here.", "2024-04-01", "shared-hash")],
        )
        leaked = _window(
            "test.example",
            "drop-me",
            [_article(2, "Different wording.", "2024-04-02", "shared-hash")],
        )
        dropped = find_dropped_keys(
            [train, leaked],
            {"train.example": "train", "test.example": "test"},
        )
        self.assertEqual([row["sampleCode"] for row in dropped], ["drop-me"])
        self.assertEqual(dropped[0]["articleKey"], 2)
        self.assertIn("headlineHash", dropped[0]["reason"])

    def test_normalized_headline_drops_validation_copy(self) -> None:
        train = _window(
            "train.example",
            "keep",
            [_article(1, "Hello   WORLD", "2024-04-01", "hash-a")],
        )
        leaked = _window(
            "val.example",
            "drop-me",
            [_article(9, "hello world", "2024-04-02", "hash-b")],
        )
        dropped = find_dropped_keys(
            [train, leaked],
            {"train.example": "train", "val.example": "validation"},
        )
        self.assertEqual([row["key"] for row in dropped], ["drop-me:9"])
        self.assertEqual(dropped[0]["reason"], "normalizedHeadline")

    def test_same_partition_duplicate_is_kept(self) -> None:
        left = _window(
            "a.example",
            "a",
            [_article(1, "Same wire", "2024-04-01", "same")],
        )
        right = _window(
            "b.example",
            "b",
            [_article(2, "Same wire", "2024-04-01", "same")],
        )
        dropped = find_dropped_keys(
            [left, right],
            {"a.example": "train", "b.example": "train"},
        )
        self.assertEqual(dropped, [])

    def test_validation_kept_when_only_test_is_the_later_copy(self) -> None:
        validation = _window(
            "val.example",
            "val",
            [_article(1, "Shared wire", "2024-04-01", "same")],
        )
        test = _window(
            "test.example",
            "test",
            [_article(2, "Shared wire", "2024-04-02", "same")],
        )
        dropped = find_dropped_keys(
            [validation, test],
            {"val.example": "validation", "test.example": "test"},
        )
        self.assertEqual([row["sampleCode"] for row in dropped], ["test"])

    def test_label_joins_on_sample_code_or_window(self) -> None:
        by_code, by_window = index_labels(
            [
                {
                    "domain": "a.example",
                    "windowStart": "2024-04-01",
                    "windowEnd": "2024-04-02",
                    "label": "CENTER",
                    "fixture": True,
                }
            ]
        )
        found = lookup_label(
            {
                "domain": "a.example",
                "windowStart": "2024-04-01",
                "windowEnd": "2024-04-02",
            },
            by_code,
            by_window,
        )
        self.assertIsNotNone(found)
        assert found is not None
        self.assertEqual(found["label"], "CENTER")

    def test_ineligible_gates(self) -> None:
        base = _eligible("a.example", "ok")
        self.assertFalse(ineligible(base))
        flagged = {**base, "eligible": False}
        self.assertTrue(ineligible(flagged))
        short = {**base, "articles": base["articles"][:3], "eligible": True}
        self.assertTrue(ineligible(short))
        one_date = {
            **base,
            "eligible": True,
            "articles": [{**article, "publishedDateKey": "2024-04-01"} for article in base["articles"]],
        }
        self.assertTrue(ineligible(one_date))
        missing = {
            **base,
            "eligible": True,
            "articles": [{**article, "headline": None} for article in base["articles"]],
        }
        self.assertTrue(ineligible(missing))

    def test_threshold_picks_highest_coverage_on_the_bar(self) -> None:
        curve = [
            {"threshold": 0.0, "accuracy": 0.5, "accepted": 4, "coverage": 1.0, "eligible": 4},
            {"threshold": 0.5, "accuracy": 1.0, "accepted": 2, "coverage": 0.5, "eligible": 4},
            {"threshold": 0.8, "accuracy": 1.0, "accepted": 1, "coverage": 0.25, "eligible": 4},
        ]
        self.assertEqual(choose_threshold(curve, 0.75), 0.5)
        self.assertEqual(choose_threshold(curve, 0.5), 0.0)
        self.assertEqual(choose_threshold(curve, 1.0), 0.5)
        self.assertEqual(choose_threshold([], None), 0.5)

    def test_cross_spectrum_is_separate_from_adjacent(self) -> None:
        self.assertEqual(error_kind("LEFT", "RIGHT"), "cross")
        self.assertEqual(error_kind("LEAN_LEFT", "LEAN_RIGHT"), "cross")
        self.assertEqual(error_kind("RIGHT", "LEFT"), "cross")
        self.assertEqual(error_kind("LEFT", "LEAN_LEFT"), "adjacent")
        self.assertEqual(error_kind("CENTER", "LEAN_RIGHT"), "adjacent")
        self.assertEqual(error_kind("LEFT", "CENTER"), "other")
        self.assertEqual(error_kind("CENTER", "CENTER"), "correct")

        samples = [
            _eligible("a.example", "s1"),
            _eligible("b.example", "s2"),
            _eligible("c.example", "s3"),
        ]
        labels = [
            {"sampleCode": "s1", "label": "LEFT", "fixture": False},
            {"sampleCode": "s2", "label": "LEFT", "fixture": False},
            {"sampleCode": "s3", "label": "LEFT", "fixture": False},
        ]
        proposals = [
            {"abstain": False, "proposedBias": "RIGHT"},
            {"abstain": False, "proposedBias": "LEAN_LEFT"},
            {"abstain": False, "proposedBias": "CENTER"},
        ]
        partitions = {"a.example": "test", "b.example": "test", "c.example": "test"}
        report = build_report(
            samples,
            labels,
            proposals,
            partitions,
            [],
            threshold=0.5,
            model_version="test",
            majority_class="LEFT",
            accuracy_versus_coverage=[],
            diagnostic="unavailable",
        )
        self.assertEqual(report["crossSpectrumReversals"], 1)
        self.assertEqual(report["adjacentClassErrors"], 1)
        self.assertEqual(report["otherClassErrors"], 1)
        self.assertTrue(report["measured"])
        self.assertIsNone(report["reason"])
        self.assertEqual(
            report["reviewerAgreement"],
            {"pairAgreement": None, "cohensKappa": None, "adjudicated": None},
        )

    def test_fixture_flag_forces_measured_false(self) -> None:
        sample = _eligible("a.example", "s1", fixture=True)
        report = build_report(
            [sample],
            [{"sampleCode": "s1", "label": "LEFT", "fixture": False}],
            [{"abstain": False, "proposedBias": "LEFT"}],
            {"a.example": "test"},
            [],
            threshold=0.0,
            model_version="test",
            majority_class="LEFT",
            accuracy_versus_coverage=[],
            diagnostic="unavailable",
        )
        self.assertFalse(report["measured"])
        self.assertEqual(report["reason"], "fixture")
        self.assertTrue(report["trainedOnFixtures"])

    def test_inconclusive_abstention_rate(self) -> None:
        samples = [_eligible("a.example", "s1"), _eligible("b.example", "s2")]
        labels = [
            {"sampleCode": "s1", "label": "INCONCLUSIVE", "fixture": False},
            {"sampleCode": "s2", "label": "INCONCLUSIVE", "fixture": False},
        ]
        proposals = [
            {"abstain": True, "proposedBias": None},
            {"abstain": False, "proposedBias": "CENTER"},
        ]
        report = build_report(
            samples,
            labels,
            proposals,
            {"a.example": "test", "b.example": "test"},
            [],
            threshold=0.5,
            model_version="test",
            majority_class="CENTER",
            accuracy_versus_coverage=[],
            diagnostic="unavailable",
        )
        self.assertEqual(report["inconclusiveAbstention"]["labels"], 2)
        self.assertEqual(report["inconclusiveAbstention"]["abstained"], 1)
        self.assertEqual(report["inconclusiveAbstention"]["rate"], 0.5)
        self.assertIsNone(report["accuracyAmongAccepted"])

    def test_ordinary_samples_have_no_event_diagnostic(self) -> None:
        sample = _eligible("a.example", "s1", fixture=False)
        self.assertEqual(event_diagnostic([sample], None), "unavailable")


class FixturePipelineTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp = tempfile.TemporaryDirectory()
        cls.model = Path(cls._tmp.name) / "model"
        code = train_main(
            [
                "--samples",
                str(FIXTURES / "samples.jsonl"),
                "--labels",
                str(FIXTURES / "labels.jsonl"),
                "--out",
                str(cls.model),
            ]
        )
        if code != 0:
            raise AssertionError(f"train exited {code}")
        cls.threshold_bytes = (cls.model / "threshold.json").read_bytes()
        cls.report_path = Path(cls._tmp.name) / "eval.json"
        eval_code = eval_mod.main(["--model", str(cls.model), "--report", str(cls.report_path)])
        if eval_code != 0:
            raise AssertionError(f"eval exited {eval_code}")
        cls.bundle = load_bundle(cls.model, require_labels=True)
        cls.samples = read_jsonl(FIXTURES / "samples.jsonl")
        cls.labels = read_jsonl(FIXTURES / "labels.jsonl")
        cls.proposals = propose_all(cls.bundle, cls.samples)
        cls.report = json.loads(cls.report_path.read_text(encoding="utf-8"))

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp.cleanup()

    def _proposal_for(self, sample: dict) -> dict:
        for proposal in self.proposals:
            if (
                proposal["domain"] == sample["domain"]
                and proposal["windowStart"] == sample["windowStart"]
                and proposal["windowEnd"] == sample["windowEnd"]
            ):
                return proposal
        raise AssertionError(f"no proposal for {sample['sampleCode']}")

    def test_fixture_split_and_five_training_classes(self) -> None:
        partitions = self.bundle["partitions"]
        self.assertEqual(partitions, assign_partitions(sample["domain"] for sample in self.samples))
        groups = {name: set() for name in ("train", "validation", "test")}
        for domain, part in partitions.items():
            groups[part].add(domain)
        self.assertTrue(groups["train"].isdisjoint(groups["validation"]))
        self.assertTrue(groups["train"].isdisjoint(groups["test"]))
        self.assertTrue(groups["validation"].isdisjoint(groups["test"]))
        left_windows = [
            sample
            for sample in self.samples
            if sample["sampleCode"] in {"fx-train-left", "fx-train-left-b"}
        ]
        self.assertEqual(len(left_windows), 2)
        self.assertEqual(len({sample["domain"] for sample in left_windows}), 1)
        by_code, by_window = index_labels(self.labels)
        trained = set()
        for sample in self.samples:
            if partitions[sample["domain"]] != "train" or ineligible(sample):
                continue
            name = label_name(lookup_label(sample, by_code, by_window))
            if name in CLASSES:
                trained.add(name)
        self.assertEqual(trained, set(CLASSES))
        self.assertTrue(groups["test"])

    def test_vectorizer_sees_headline_tokens_only(self) -> None:
        vocab = set(self.bundle["vectorizer"].get_feature_names_out())
        self.assertIn("solidarity", vocab)
        self.assertNotIn("onlyintest", vocab)
        self.assertNotIn("onlyinval", vocab)
        self.assertNotIn("onlysyndicate", vocab)
        self.assertNotIn("onlythin", vocab)
        for sample in self.samples:
            stem = sample["domain"].split(".")[0]
            self.assertNotIn(stem, vocab)
            self.assertNotIn(sample["publisherCode"], vocab)
        for name in CLASSES:
            self.assertNotIn(name.lower(), vocab)

    def test_fixture_leakage_drop(self) -> None:
        codes = {row["sampleCode"] for row in self.report["droppedKeys"]}
        self.assertIn("fx-syndicate", codes)
        self.assertNotIn("fx-train-left", codes)
        reasons = {row["reason"] for row in self.report["droppedKeys"] if row["sampleCode"] == "fx-syndicate"}
        self.assertTrue(any("headlineHash" in reason or "normalizedHeadline" in reason for reason in reasons))

    def test_abstain_on_ineligible(self) -> None:
        thin = next(sample for sample in self.samples if sample["sampleCode"] == "fx-thin")
        self.assertTrue(ineligible(thin))
        proposal = self._proposal_for(thin)
        self.assertTrue(proposal["abstain"])
        self.assertIsNone(proposal["proposedBias"])
        self.assertIsNone(proposal["side"])
        self.assertEqual(proposal["confidence"], 0.0)
        self.assertEqual(proposal["evidence"], [])
        self.assertIs(proposal["notAMeasurement"], True)

        flagged = _eligible("flag.example", "flagged")
        flagged["eligible"] = False
        flagged["articles"] = [
            {**article, "headline": f"Today solidarity clerks kept fixture note {index}."}
            for index, article in enumerate(flagged["articles"])
        ]
        forced = propose_all(self.bundle, [flagged])[0]
        self.assertTrue(forced["abstain"])
        self.assertEqual(forced["confidence"], 0.0)

        short = _eligible("short.example", "short")
        short["articles"] = short["articles"][:3]
        short["eligible"] = True
        self.assertTrue(propose_all(self.bundle, [short])[0]["abstain"])

        one_date = _eligible("date.example", "one-date")
        one_date["articles"] = [
            {**article, "publishedDateKey": "2024-04-01"} for article in one_date["articles"]
        ]
        one_date["eligible"] = True
        abstained = propose_all(self.bundle, [one_date])[0]
        self.assertTrue(abstained["abstain"])
        self.assertEqual(abstained["confidence"], 0.0)
        self.assertIsNone(abstained["why"])
        self.assertEqual(abstained["evidence"], [])

        missing = _eligible("missing.example", "missing-text")
        missing["articles"] = [{**article, "headline": None} for article in missing["articles"]]
        missing["eligible"] = True
        missed = propose_all(self.bundle, [missing])[0]
        self.assertTrue(missed["abstain"])
        self.assertEqual(missed["confidence"], 0.0)
        self.assertIsNone(missed["proposedBias"])
        self.assertIsNone(missed["why"])
        self.assertEqual(missed["evidence"], [])

    def test_low_probability_abstain_shape(self) -> None:
        sample = next(row for row in self.samples if row["sampleCode"] == "fx-val-center")
        bundle = dict(self.bundle)
        bundle["threshold"] = 1.01
        proposal = propose_all(bundle, [sample])[0]
        self.assertEqual(list(proposal), list(PROPOSAL_KEYS))
        self.assertTrue(proposal["abstain"])
        self.assertIsNone(proposal["proposedBias"])
        self.assertIsNone(proposal["side"])
        self.assertEqual(proposal["confidence"], 0.0)
        self.assertEqual(proposal["evidence"], [])
        self.assertIs(proposal["notAMeasurement"], True)
        self.assertIs(proposal["alreadyInSeedCatalog"], sample["alreadyInSeedCatalog"])

    def test_supported_rows_quote_the_snapshot(self) -> None:
        supported = [row for row in self.proposals if row["abstain"] is False]
        self.assertTrue(supported)
        for sample in self.samples:
            proposal = self._proposal_for(sample)
            self.assertIs(proposal["notAMeasurement"], True)
            self.assertIs(proposal["alreadyInSeedCatalog"], sample["alreadyInSeedCatalog"])
            self.assertEqual(list(proposal), list(PROPOSAL_KEYS))
            if proposal["abstain"]:
                continue
            self.assertEqual(proposal["side"], SIDE[proposal["proposedBias"]])
            self.assertGreaterEqual(len(proposal["evidence"]), 2)
            self.assertIn("Highest-weight tokens on the averaged headline vector:", proposal["why"])
            pairs = {(article["articleKey"], article["headline"]) for article in sample["articles"]}
            headlines = [article["headline"] for article in sample["articles"]]
            self.assertIn(proposal["wouldChangeMyMind"], headlines)
            for item in proposal["evidence"]:
                self.assertEqual(list(item), ["articleKey", "headline"])
                self.assertIn((item["articleKey"], item["headline"]), pairs)

    def test_measured_false_on_fixtures(self) -> None:
        self.assertFalse(self.report["measured"])
        self.assertEqual(self.report["reason"], "fixture")
        self.assertTrue(self.report["trainedOnFixtures"])
        self.assertEqual(self.threshold_bytes, (self.model / "threshold.json").read_bytes())
        self.assertEqual(
            self.report["accuracyVersusCoverage"],
            self.bundle["thresholdDoc"]["accuracyVersusCoverage"],
        )
        self.assertTrue(self.report["accuracyVersusCoverage"])
        self.assertEqual(self.report["threshold"], self.bundle["threshold"])
        self.assertGreaterEqual(self.report["sampleCount"], 1)
        self.assertGreaterEqual(self.report["outletCount"], 1)
        self.assertEqual(set(self.report["perClass"]), set(CLASSES))
        self.assertIn("macroF1", self.report)
        self.assertEqual(
            self.report["confusionMatrix"]["labels"],
            list(CLASSES),
        )
        self.assertEqual(
            self.report["reviewerAgreement"],
            {"pairAgreement": None, "cohensKappa": None, "adjudicated": None},
        )
        self.assertGreaterEqual(self.report["inconclusiveAbstention"]["labels"], 1)
        self.assertIsInstance(self.report["majorityBaselineMacroF1"], float)
        self.assertLessEqual(self.report["accepted"], self.report["eligible"])
        diagnostic = self.report["eventDiagnostic"]
        self.assertIsInstance(diagnostic, dict)
        self.assertTrue(diagnostic["fixtureOnly"])
        self.assertEqual(diagnostic["kind"], "wording-ablation")
        tokens = [pair["token"] for pair in diagnostic["pairs"]]
        self.assertIn("Calderbill", tokens)
        self.assertNotIn("Today", tokens)
        self.assertIn("Calderbill", [row["token"] for row in event_tokens(self.samples)])

    def test_missing_labels_exit_without_a_score(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "model"
            shutil.copytree(self.model, dest)
            (dest / "labels.jsonl").unlink()
            report = Path(tmp) / "eval.json"
            report.write_text("SENTINEL", encoding="utf-8")
            code = eval_mod.main(["--model", str(dest), "--report", str(report)])
            self.assertNotEqual(code, 0)
            self.assertEqual(report.read_text(encoding="utf-8"), "SENTINEL")


if __name__ == "__main__":
    unittest.main()
