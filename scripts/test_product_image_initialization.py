"""空库初始化与重复初始化最终结构核对（真实 PostgreSQL，隔离新库）。"""

import json
import os
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONTAINER = os.getenv("COMMERCE_MEDIA_PG_CONTAINER")
PG_USER = os.getenv("COMMERCE_MEDIA_PG_USER", "commerce_bootstrap")
PG_PASSWORD = os.getenv("COMMERCE_MEDIA_PG_PASSWORD", "bootstrap-test")


def psql(database, sql, transactional=False):
    cmd = ["docker", "exec", "-i", "-e", f"PGPASSWORD={PG_PASSWORD}", CONTAINER,
           "psql", "-U", PG_USER, "-d", database, "-At", "-v", "ON_ERROR_STOP=1"]
    if transactional:
        cmd.append("--single-transaction")
    return subprocess.run(cmd, input=sql, capture_output=True, text=True, encoding="utf-8")


def flyway(database, target):
    env = dict(os.environ, COMMERCE_PG_URL=f"jdbc:postgresql://127.0.0.1:15439/{database}",
               COMMERCE_PG_MIGRATION_PASSWORD="migration-test")
    result = subprocess.run(
        [str(ROOT / "backend/mvnw.cmd"), "-o", "-f", "backend/pom.xml", "-Ppostgres-init",
         "flyway:migrate", f"-Dflyway.target={target}"],
        cwd=ROOT, env=env, capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if result.returncode != 0:
        raise AssertionError(result.stdout[-2000:] + result.stderr[-2000:])
    return result


@unittest.skipUnless(CONTAINER, "需要显式指定 PostgreSQL 测试容器")
class ProductImageInitializationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        import time
        cls.database = "commerce_image_init_" + str(int(time.time()))[-10:]
        admin = psql("postgres", f"CREATE DATABASE {cls.database};")
        assert admin.returncode == 0, admin.stderr
        bootstrap = (ROOT / "scripts/postgresql/001-bootstrap.sql").read_text(encoding="utf-8")
        lines = [line.replace(':"database"', f'"{cls.database}"')
                 for line in bootstrap.splitlines() if not line.startswith("\\") and not line.startswith("CREATE ROLE ")]
        result = psql(cls.database, "\n".join(lines) + "\n")
        assert result.returncode == 0, result.stderr

    @classmethod
    def tearDownClass(cls):
        psql("postgres", f"DROP DATABASE IF EXISTS {cls.database};")

    def test_empty_install_and_repeat_initialization_preserve_operator_changes(self):
        # postgres-init 的 Flyway locations 同时包含结构迁移与 seed；按版本顺序 V019 → V020 → V022。
        flyway(self.database, "19")
        flyway(self.database, "20")
        flyway(self.database, "22")

        summary = psql(self.database, """
            SELECT 'version=' || MAX(version) FROM commerce.flyway_schema_history;
            SELECT 'legacyTable=' || COALESCE(to_regclass('commerce.product_media')::text, 'NONE');
            SELECT 'legacyColumn=' || count(*) FROM information_schema.columns
                WHERE table_schema='commerce' AND table_name='products' AND column_name='image_url';
            SELECT 'demoPrimary=' || count(*) FROM commerce.products p
                JOIN commerce.media_assets a ON a.id=p.primary_asset_id
                WHERE a.product_id=p.id AND a.status='READY_BOUND';
            """).stdout.strip().splitlines()
        self.assertIn("version=022", summary)
        self.assertIn("legacyTable=NONE", summary)
        self.assertIn("legacyColumn=0", summary)
        self.assertIn("demoPrimary=2", summary)

        # 运营修改主图与修订号，再重复执行初始化入口（历史种子与迁移不会覆盖）。
        changed = psql(self.database, """
            UPDATE commerce.products SET revision=20 WHERE product_code='PRODUCT-1';
            UPDATE commerce.categories SET name='运营分类' WHERE category_code='CAT-1';
            INSERT INTO commerce.orders (id, order_number, customer_id, order_status, total_amount)
                VALUES (9501, 'INIT-REPEAT-ORDER', 1, 'PAID', 129.00);
            """)
        self.assertEqual(changed.returncode, 0, changed.stderr)
        flyway(self.database, "22")
        after = psql(self.database, """
            SELECT revision::text FROM commerce.products WHERE product_code='PRODUCT-1';
            SELECT name FROM commerce.categories WHERE category_code='CAT-1';
            SELECT count(*)::text FROM commerce.orders WHERE id=9501;
            """).stdout.strip().splitlines()
        self.assertEqual(after, ["20", "运营分类", "1"])
        print(json.dumps({"database": self.database, "finalVersion": "022", "demoPrimary": 2,
                          "repeatInitialization": "PRESERVED"}, ensure_ascii=False))


if __name__ == "__main__":
    unittest.main()
