"""演示图片清单、装入幂等及真实 PostgreSQL 增量替图回归。"""
import hashlib
import io
import json
import os
import re
from pathlib import Path
import subprocess
import struct
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
MEDIA = ROOT / "demo/media"
SEED = ROOT / "backend/src/main/resources/db/seed/postgresql/V020__demo_product_photos.sql"
MANIFEST = json.loads((MEDIA / "manifest.json").read_text(encoding="utf-8"))


def jpeg_dimensions(data):
    """读取 JPEG SOF 尺寸，测试无需额外安装图像处理依赖。"""
    stream = io.BytesIO(data)
    if stream.read(2) != b"\xff\xd8":
        raise ValueError("不是 JPEG")
    while True:
        prefix = stream.read(1)
        if prefix != b"\xff":
            raise ValueError("JPEG 缺少 SOF")
        marker = stream.read(1)
        while marker == b"\xff":
            marker = stream.read(1)
        length = struct.unpack(">H", stream.read(2))[0]
        if marker in (b"\xc0", b"\xc1", b"\xc2"):
            _, height, width = struct.unpack(">BHH", stream.read(5))
            return width, height
        stream.seek(length - 2, io.SEEK_CUR)


class DemoMediaTest(unittest.TestCase):
    def test_default_flyway_locations_have_unique_versions(self):
        versions = {}
        for directory in ("migration/postgresql", "seed/postgresql"):
            root = ROOT / "backend/src/main/resources/db" / directory
            for script in root.glob("V*__*.sql"):
                version = tuple(int(part) for part in re.split(r"[._]", script.name[1:].split("__", 1)[0]))
                self.assertNotIn(version, versions, f"重复 Flyway 版本：{versions.get(version)} / {script}")
                versions[version] = script

    def test_manifest_files_and_jpeg_dimensions_match_seed(self):
        sql = SEED.read_text(encoding="utf-8")
        for entry in MANIFEST:
            data = (MEDIA / entry["file"]).read_bytes()
            self.assertEqual(hashlib.sha256(data).hexdigest(), entry["sha256"])
            if "source" in entry:
                self.assertTrue(data.startswith(b"\xff\xd8\xff"))
                self.assertIn(entry["file"], sql)
                self.assertIn(entry["sha256"], sql)
                self.assertIn(entry["productCode"], sql)
                self.assertIn(entry["categoryCode"], sql)
                width, height = jpeg_dimensions(data)
                self.assertIn(f"{len(data)}, {width}, {height}", sql)

    def run_seed(self, directory, *arguments):
        return subprocess.run(
            ["pwsh", "-NoProfile", "-File", str(ROOT / "scripts/seed-demo-media.ps1"),
             "-MediaDirectory", str(directory), *arguments],
            capture_output=True, text=True, encoding="utf-8", errors="replace",
        )

    def test_copy_dry_run_idempotence_and_conflict(self):
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "media"
            self.assertEqual(self.run_seed(destination).returncode, 0)
            self.assertFalse(destination.exists())
            for _ in range(2):
                result = self.run_seed(destination, "-Apply")
                self.assertEqual(result.returncode, 0, result.stderr)
            for entry in MANIFEST:
                self.assertEqual((destination / entry["file"]).read_bytes(), (MEDIA / entry["file"]).read_bytes())
            conflict = destination / MANIFEST[0]["file"]
            conflict.write_bytes(b"operator-owned-content")
            self.assertNotEqual(self.run_seed(destination, "-Apply").returncode, 0)
            self.assertEqual(conflict.read_bytes(), b"operator-owned-content")

    def test_invalid_manifest_does_not_copy_anything(self):
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "media"
            manifest = Path(temporary) / "invalid.json"
            for invalid in [
                [MANIFEST[0], {"file": "../escape.jpg", "sha256": "0" * 64}],
                [MANIFEST[0], MANIFEST[0]],
                [MANIFEST[0], {"file": MANIFEST[1]["file"], "sha256": "0" * 64}],
            ]:
                manifest.write_text(json.dumps(invalid), encoding="utf-8")
                result = self.run_seed(destination, "-Apply", "-ManifestPath", str(manifest))
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(destination.exists())

    @unittest.skipUnless(os.getenv("COMMERCE_MEDIA_PG_CONTAINER"), "需要显式指定 PostgreSQL 测试容器")
    def test_postgres_upgrade_preserves_operator_images_and_is_repeatable(self):
        # 所有写入都发生在会话临时表中；不访问或修改运行实例的业务表。
        setup = """
BEGIN;
CREATE TEMP TABLE accounts(id BIGINT PRIMARY KEY, account_role TEXT);
CREATE TEMP TABLE categories(id BIGINT PRIMARY KEY, category_code TEXT);
CREATE TEMP TABLE products(id BIGINT PRIMARY KEY, product_code TEXT, category_id BIGINT,
                          revision INTEGER DEFAULT 7, image_url TEXT, updated_at TIMESTAMPTZ);
CREATE TEMP TABLE media_assets(id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider TEXT, object_key TEXT UNIQUE, format TEXT, byte_size BIGINT, width INTEGER,
    height INTEGER, sha256 TEXT, status TEXT, uploaded_by BIGINT, updated_at TIMESTAMPTZ);
CREATE TEMP TABLE product_media(product_id BIGINT, asset_id BIGINT UNIQUE,
                               position INTEGER, is_primary BOOLEAN, PRIMARY KEY(product_id,asset_id));
CREATE UNIQUE INDEX ON product_media(product_id,position);
CREATE UNIQUE INDEX ON product_media(product_id) WHERE is_primary;
INSERT INTO accounts VALUES (305,'ADMIN');
INSERT INTO categories VALUES (91,'CAT-1'),(92,'CAT-2');
INSERT INTO products(id,product_code,category_id) VALUES (201,'PRODUCT-1',91),(202,'PRODUCT-2',92);
"""
        for index, entry in enumerate(MANIFEST[:2]):
            setup += f"""
INSERT INTO media_assets(object_key,sha256,status) VALUES ('{entry['file']}','{entry['sha256']}','READY_BOUND');
INSERT INTO product_media VALUES ({201 + index},{1 + index},0,TRUE);
"""
        migration = SEED.read_text(encoding="utf-8")
        assertion = """
DO $$ BEGIN
    IF (SELECT count(*) FROM product_media m JOIN media_assets a ON a.id=m.asset_id
        WHERE a.format='JPEG' AND a.status='READY_BOUND') <> 2 THEN
        RAISE EXCEPTION 'photos not bound';
    END IF;
    IF EXISTS (SELECT 1 FROM products p JOIN product_media m ON m.product_id=p.id
               WHERE p.revision<>8 OR p.image_url <> '/api/media/' || m.asset_id) THEN
        RAISE EXCEPTION 'revision or primary URL not updated';
    END IF;
    IF (SELECT count(*) FROM media_assets WHERE status='READY_UNBOUND') <> 2 THEN
        RAISE EXCEPTION 'old assets not retained unbound';
    END IF;
END $$;
"""
        # 再次执行不应创建新资产或增加修订。
        repeat = """
DO $$ BEGIN
    IF (SELECT count(*) FROM media_assets) <> 4 OR EXISTS (SELECT 1 FROM products WHERE revision<>8) THEN
        RAISE EXCEPTION 'not idempotent';
    END IF;
END $$;
-- 重置临时用例：运营替换了商品 1 的图片，商品 2 已调整分类。
TRUNCATE product_media, media_assets RESTART IDENTITY;
UPDATE products SET revision=20, image_url='/operator-image';
UPDATE products SET category_id=91 WHERE product_code='PRODUCT-2';
"""
        for index, entry in enumerate(MANIFEST[:2]):
            key = "operator.jpg" if index == 0 else entry["file"]
            repeat += f"""
INSERT INTO media_assets(object_key,sha256,status) VALUES ('{key}','{entry['sha256']}','READY_BOUND');
INSERT INTO product_media VALUES ({201 + index},{1 + index},0,TRUE);
"""
        preserved = """
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM products WHERE revision<>20 OR image_url<>'/operator-image')
       OR (SELECT count(*) FROM media_assets)<>2 THEN
        RAISE EXCEPTION 'operator changes overwritten';
    END IF;
END $$;
ROLLBACK;
"""
        sql = setup + migration + assertion + migration + repeat + migration + preserved
        result = subprocess.run(
            ["docker", "exec", "-i", os.environ["COMMERCE_MEDIA_PG_CONTAINER"], "psql",
             "-U", os.getenv("COMMERCE_MEDIA_PG_USER", "commerce_bootstrap"),
             "-d", os.getenv("COMMERCE_MEDIA_PG_DATABASE", "commerce"), "-v", "ON_ERROR_STOP=1", "-q"],
            input=sql, capture_output=True, text=True, encoding="utf-8",
        )
        self.assertEqual(result.returncode, 0, result.stderr)


if __name__ == "__main__":
    unittest.main()
