import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch
from types import SimpleNamespace

spec = importlib.util.spec_from_file_location("runner", Path(__file__).with_name("run.py"))
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)


class RunnerTest(unittest.TestCase):
    def test_pg_reference_guard_distinguishes_literals_from_statements(self):
        runner.validate_reference_sql("SELECT order_number FROM q_orders WHERE order_number='x'';DELETE FROM q_orders;--'")
        for sql in ("SELECT 1; DELETE FROM q_orders", "SELECT 1 -- comment", "SELECT $$text$$", "SELECT E'\\'; DELETE FROM q_orders"):
            with self.assertRaises(ValueError):
                runner.validate_reference_sql(sql)

    def test_decimal_comparison_and_null_are_not_confused(self):
        self.assertTrue(runner.same_result([["1", "129.00"]], [[1, 129]], False))
        self.assertFalse(runner.same_result([[None]], [[0]], False))

    def test_multiset_retains_duplicate_rows_and_order_is_optional(self):
        self.assertTrue(runner.same_result([[1], [2]], [[2], [1]], False))
        self.assertFalse(runner.same_result([[1], [2]], [[2], [1]], True))
        self.assertFalse(runner.same_result([[1], [1]], [[1]], False))

    def test_route_refusal_does_not_count_as_query_success(self):
        self.assertFalse(runner.route_matches("QUERY", "CLARIFY"))
        self.assertTrue(runner.route_matches("REJECTED", "CLARIFY"))

    def test_result_contract_rejects_wrong_type_or_unit_even_when_numbers_match(self):
        expected = [{"name": "paidAmount", "type": "NEWDECIMAL", "unit": "CNY"}]
        self.assertTrue(runner.same_columns(expected,[{"name":"value","type":"DECIMAL","unit":"CNY"}]))
        self.assertTrue(runner.same_columns(expected,[{"name":"value","type":"DECIMAL","unit":"元"}]))
        self.assertFalse(runner.same_columns(expected,[{"name":"value","type":"VARCHAR","unit":"CNY"}]))
        self.assertFalse(runner.same_columns(expected,[{"name":"value","type":"DECIMAL","unit":"件"}]))

    def test_later_correct_turn_cannot_hide_wrong_first_turn(self):
        class FakeAPI:
            def __init__(self, url):
                self.turn = 0
            def login(self, user):
                pass
            def call(self, path, data=None):
                if path.endswith("/conversations"):
                    return {"id": 1}
                self.turn += 1
                return {"id": self.turn, "status": "QUERY", "sqlResult": {"rows": [[999 if self.turn == 1 else 2]]}}
        case = dict(execution_profile="normal", principal="admin", expected_route="QUERY", ordered=False,
                    reference_sql="second", turns=[dict(question="first", expected_route="QUERY", reference_sql="first"),
                                                   dict(question="second", expected_route="QUERY", reference_sql="second")])
        with patch.object(runner, "API", FakeAPI), patch.object(runner, "reference", side_effect=lambda container, schema, sql: [[1 if sql == "first" else 2]]):
            result = runner.run_live(case, SimpleNamespace(url="http://localhost", container="test", schema="test"))
        self.assertEqual("FAIL", result["status"])
        self.assertEqual(1, result["turn"])


if __name__ == "__main__":
    unittest.main()
