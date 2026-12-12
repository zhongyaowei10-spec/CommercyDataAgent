import importlib.util
import json
from decimal import Decimal
from pathlib import Path
import unittest
import re

SPEC = importlib.util.spec_from_file_location("dataset", Path(__file__).with_name("generate.py"))
dataset = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(dataset)


class DatasetTest(unittest.TestCase):
    def test_core_ledger_and_inventory_match_independent_literals(self):
        data = dataset.build_dataset("golden-v1")
        events = data["tables"]["order_events"]
        self.assertEqual(Decimal("1095.00"), sum(Decimal(e["amount"]) for e in events if e["event_type"] == "PAYMENT"))
        self.assertEqual(Decimal("279.00"), sum(Decimal(e["amount"]) for e in events if e["event_type"] == "REFUND"))
        self.assertEqual(9, sum(e["event_type"] == "PAYMENT" for e in events))
        self.assertEqual([(26, 0), (14, 1), (18, 0)], [(s["stock_quantity"], s["reserved_quantity"]) for s in data["tables"]["skus"]])
        for m in data["tables"]["inventory_movements"]:
            self.assertEqual(m["stock_after"], m["stock_before"] + m["stock_delta"])
            self.assertGreaterEqual(m["stock_after"], m["reserved_after"])
        self.assertEqual(5, len(data["tables"]["refund_attempts"]))

    def test_scale_is_reproducible_and_has_required_coverage(self):
        a = dataset.build_dataset("coverage-v1")
        b = dataset.build_dataset("coverage-v1")
        self.assertEqual(a["manifest"]["sha256"], b["manifest"]["sha256"])
        self.assertEqual(3000, len(a["tables"]["orders"]))
        self.assertEqual(200, len(a["tables"]["customer_profiles"]))
        self.assertEqual(40, len(a["tables"]["skus"]))
        self.assertTrue(any(x["status"] == "FAILED" for x in a["tables"]["payment_attempts"]))
        self.assertTrue(any(x["refund_status"] == "FAILED" for x in a["tables"]["order_refunds"]))

    def test_evaluation_has_100_unique_cases_and_family_disjoint_splits(self):
        root = Path(__file__).resolve().parents[2]
        cases = json.loads((root / "evaluation/cases.json").read_text(encoding="utf-8"))
        self.assertEqual(100, len(cases))
        self.assertEqual(100, len({c["case_id"] for c in cases}))
        self.assertEqual({"development": 60, "validation": 20, "holdout": 20}, {k: sum(c["split"] == k for c in cases) for k in ("development", "validation", "holdout")})
        families = {}
        query_splits = {}
        for case in cases:
            self.assertTrue(case["turns"])
            self.assertTrue(case["expected_semantics"])
            families.setdefault(case["family"], set()).add(case["split"])
            if case["expected_route"] == "QUERY":
                self.assertTrue(case["reference_sql"])
            for turn in case["turns"]:
                if turn["expected_route"] == "QUERY":
                    self.assertTrue(turn.get("reference_sql"))
                    shape=re.sub(r"'(?:''|[^'])*'","?",turn["reference_sql"].lower())
                    shape=re.sub(r"\b\d+\b","?",shape)
                    shape=re.sub(r"\bas\s+\w+\b","as output",shape)
                    shape=re.sub(r"\s+"," ",shape)
                    query_splits.setdefault(shape,set()).add(case["split"])
        self.assertTrue(all(len(s) == 1 for s in families.values()))
        self.assertTrue(all(len(s) == 1 for s in query_splits.values()),"多轮中的中间查询也不得跨集合泄漏")


if __name__ == "__main__":
    unittest.main()
