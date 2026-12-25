"""商品图片受控迁移入口的只读预检判定测试（不替代真实 PG 验收）。"""

import importlib.util
import tempfile
import unittest
from pathlib import Path

_SCRIPT = Path(__file__).resolve().parent / "product-image-migration.py"
_SPEC = importlib.util.spec_from_file_location("product_image_migration", _SCRIPT)
migration = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(migration)


class PreflightTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        (root / "fixture").mkdir()
        (root / "fixture/1.png").write_bytes(b"image-one")
        (root / "fixture/2.png").write_bytes(b"image-two")
        import hashlib
        self.h1 = hashlib.sha256(b"image-one").hexdigest()
        self.h2 = hashlib.sha256(b"image-two").hexdigest()
        self.responses = {
            "FROM commerce.products": ["1|/api/media/1|8"],
            "FROM commerce.product_media": ["1|1|0|t|2026-12-01 00:00:00+00"],
            "FROM commerce.media_assets": [f"1|fixture/1.png|{self.h1}|READY_BOUND"],
            "FROM commerce.orders": ["orders=1:129.00"],
        }
        original = migration.psql

        def fake_psql(url, user, password, sql, container=None):
            for key, value in self.responses.items():
                if key in sql:
                    return value
            return original(url, user, password, sql, container=container)

        migration.psql = fake_psql
        self.addCleanup(setattr, migration, "psql", original)
        self.addCleanup(self.tmp.cleanup)

    def test_normal_baseline_passes(self):
        report = migration.preflight("db", "user", "pass", self.tmp.name)
        self.assertTrue(report["ok"])
        self.assertEqual(report["products"], [{"id": 1, "revision": 8, "images": 1}])
        self.assertEqual(report["transactions"], ["orders=1:129.00"])

    def test_url_difference_is_reported_without_blocking(self):
        self.responses["FROM commerce.products"] = ["1|/api/media/9999|8"]
        report = migration.preflight("db", "user", "pass", self.tmp.name)
        self.assertTrue(report["ok"])
        self.assertTrue(any(i.startswith("URL_DIFFERENCE:") for i in report["issues"]))

    def test_missing_file_and_primary_gap_block(self):
        (Path(self.tmp.name) / "fixture/1.png").unlink()
        self.responses["FROM commerce.product_media"] = ["1|1|0|f|2026-12-01 00:00:00+00"]
        report = migration.preflight("db", "user", "pass", self.tmp.name)
        self.assertFalse(report["ok"])
        self.assertTrue(any(i.startswith("MISSING_FILE:") for i in report["issues"]))
        self.assertTrue(any(i.startswith("PRIMARY_COUNT_INVALID:") for i in report["issues"]))


if __name__ == "__main__":
    unittest.main()
