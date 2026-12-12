import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("runner", Path(__file__).with_name("run.py"))
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)


class RunnerTest(unittest.TestCase):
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


if __name__ == "__main__":
    unittest.main()
