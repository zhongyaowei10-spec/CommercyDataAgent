import copy
import json
from pathlib import Path
import unittest

from admin_import import build_import, bind_literals

ROOT = Path(__file__).resolve().parents[2]


class AdminImportTest(unittest.TestCase):
    def test_preserves_all_cases_splits_contracts_and_fixed_ledger(self):
        cases = json.loads((ROOT / "evaluation/cases.json").read_text("utf-8"))
        refs = json.loads((ROOT / "evaluation/reference-results.json").read_text("utf-8"))
        result = build_import(cases, refs)
        mapped = {c["caseKey"]: c for d in result["datasets"] for c in d["cases"]}
        self.assertEqual(len(mapped), 100)
        self.assertEqual(mapped["J01"]["definition"]["reference"]["rows"], [["1095.00"]])
        self.assertEqual(mapped["J01"]["definition"]["reference"]["columns"][0]["unit"], "CNY")
        for original in cases:
            target = mapped[original["case_id"]]
            self.assertEqual(target["split"], original["split"].upper())
            self.assertEqual(target["definition"]["sourceCase"], original)
            self.assertIn("LEGACY_IMPORT_REVIEW", target["definition"]["reviewRequired"])
        self.assertIn("MULTI_TURN", mapped["M01"]["definition"]["reviewRequired"])
        self.assertEqual(mapped["M01"]["definition"]["sourceCase"]["turns"], next(c for c in cases if c["case_id"] == "M01")["turns"])

    def test_refuses_duplicate_cases_and_mismatched_reference_hash(self):
        cases = json.loads((ROOT / "evaluation/cases.json").read_text("utf-8"))
        refs = json.loads((ROOT / "evaluation/reference-results.json").read_text("utf-8"))
        broken = copy.deepcopy(refs)
        broken["cases_sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            build_import(cases, broken)
        with self.assertRaises(ValueError):
            build_import(cases + [cases[0]], refs)

    def test_does_not_turn_stale_or_missing_reference_into_a_known_answer(self):
        cases = json.loads((ROOT / "evaluation/cases.json").read_text("utf-8"))
        refs = json.loads((ROOT / "evaluation/reference-results.json").read_text("utf-8"))
        refs["contracts"]["J01"]["1"]["sql_sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            build_import(cases, refs)


class LiteralBindingTest(unittest.TestCase):
    def test_preserves_literal_values_order_and_original_identifier(self):
        sql, parameters = bind_literals("SELECT `a'b` FROM orders WHERE status='PAID' AND order_number='a''b'")
        self.assertEqual(sql, "SELECT `a'b` FROM orders WHERE status=? AND order_number=?")
        self.assertEqual([p["value"] for p in parameters], ["PAID", "a'b"])
        self.assertEqual(bind_literals("SELECT ''")[1][0]["value"], "")
