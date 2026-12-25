"""版本化媒体备份恢复工具的范围与缺图校验测试（不替代真实 PG 演练）。"""

import hashlib
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

_SCRIPT = Path(__file__).resolve().parent / "storefront-media-backup.py"
_SPEC = importlib.util.spec_from_file_location("storefront_media_backup", _SCRIPT)
backup = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(backup)


class MediaBackupTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.addCleanup(self.tmp.cleanup)
        self.image = self.root / "a.png"
        self.image.write_bytes(b"image-a")
        self.digest = hashlib.sha256(b"image-a").hexdigest()
        self.manifest = {
            "migrationVersion": "22", "imageModel": "FLAT_V022",
            "dump": "commerce.dump", "dumpSha256": self.digest,
            "media": {"a.png": self.digest},
        }
        self.manifest_path = self.root / "manifest.json"
        self.manifest_path.write_text(json.dumps(self.manifest), encoding="utf-8")

    def test_verify_checks_manifest_version_and_digest(self):
        self.assertEqual(backup.assert_media_files(self.manifest, self.root), 1)
        self.image.unlink()
        with self.assertRaises(SystemExit) as failure:
            backup.assert_media_files(self.manifest, self.root)
        self.assertIn("missing", str(failure.exception))

    def test_legacy_restore_requires_explicit_isolated_opt_in(self):
        legacy = dict(self.manifest, migrationVersion="19")
        legacy_path = self.root / "legacy.json"
        legacy_path.write_text(json.dumps(legacy), encoding="utf-8")
        args = argparse = __import__("argparse").Namespace(
            container="c", database="target", dump=self.image,
            manifest=str(legacy_path), media_dir=str(self.root),
            out_media_dir=str(self.root / "out"), allow_legacy_restore=False,
        )
        original = backup.business_table_count
        backup.business_table_count = lambda *a: 0
        self.addCleanup(setattr, backup, "business_table_count", original)
        with self.assertRaises(SystemExit) as failure:
            backup.cmd_restore(args)
        self.assertIn("--allow-legacy-restore", str(failure.exception))

    def test_current_manifest_version_is_at_least_22(self):
        self.assertGreaterEqual(int(self.manifest["migrationVersion"]), backup.MIN_CURRENT_MIGRATION)


if __name__ == "__main__":
    unittest.main()
