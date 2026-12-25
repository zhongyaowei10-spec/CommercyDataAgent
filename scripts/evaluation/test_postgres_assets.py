import json
import unittest
from unittest.mock import patch
from postgres_assets import generate_assets, ROOT, pg_sql


class PgAssetTest(unittest.TestCase):
    def test_preserves_cases_groups_and_reference_values(self):
        old = json.loads((ROOT/'evaluation/cases.json').read_text('utf-8'))
        original_refs = json.loads((ROOT/'evaluation/reference-results.json').read_text('utf-8'))
        with patch("pathlib.Path.write_text", side_effect=AssertionError("资产验证不得重写工作区")):
            cases, refs, imported = generate_assets()
        self.assertEqual([c['case_id'] for c in old], [c['case_id'] for c in cases])
        for before, after in zip(old, cases):
            for key in ('split', 'fixture_module', 'expected_route', 'knowledge_rule_version'):
                self.assertEqual(before[key], after[key])
            for turn, contract in refs['contracts'][before['case_id']].items():
                self.assertEqual(original_refs['contracts'][before['case_id']][turn]['rows'], contract['rows'])
        self.assertEqual(100, sum(len(d['cases']) for d in imported['datasets']))
        self.assertEqual([['1095.00']], refs['contracts']['J01']['1']['rows'])
        self.assertTrue(all(c['dialect']=='POSTGRESQL' for c in cases))

    def test_only_converts_known_dialect_and_retains_review_gate(self):
        self.assertIn('AT TIME ZONE', pg_sql("SELECT DATE(CONVERT_TZ(e.occurred_at,'+00:00','+08:00')) FROM order_events e"))
        self.assertIn('EXTRACT(EPOCH', pg_sql('SELECT TIMESTAMPDIFF(SECOND,a,b) FROM orders'))
        with self.assertRaises(ValueError):
            pg_sql('SELECT CONVERT_TZ(secret) FROM accounts')


if __name__=='__main__':
    unittest.main()
