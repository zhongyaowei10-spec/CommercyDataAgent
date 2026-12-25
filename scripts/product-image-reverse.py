#!/usr/bin/env python3
"""商品图片模型反向转换工具（仅在放量后故障回退的隔离目标使用，默认 dry-run）。

把 V021/V022 后的新结构恢复为旧应用可写的 V019 结构，保留新增商品、图片、
订单、修订号和文件；不覆盖维护前快照。所有 DDL/DML 在同一事务内完成。
"""

import argparse
import json
import os
import subprocess

REVERSE_SQL = """
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

CREATE TABLE IF NOT EXISTS commerce.product_media (
    product_id BIGINT NOT NULL,
    asset_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (product_id, asset_id),
    CONSTRAINT fk_product_media_product FOREIGN KEY (product_id) REFERENCES commerce.products(id),
    CONSTRAINT fk_product_media_asset FOREIGN KEY (asset_id) REFERENCES commerce.media_assets(id),
    CONSTRAINT ck_product_media_position CHECK (position BETWEEN 0 AND 9)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_product_media_asset ON commerce.product_media (asset_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_product_media_position ON commerce.product_media (product_id, position);
CREATE UNIQUE INDEX IF NOT EXISTS uq_product_media_primary ON commerce.product_media (product_id) WHERE is_primary;
CREATE INDEX IF NOT EXISTS ix_product_media_product ON commerce.product_media (product_id, position);
GRANT SELECT, INSERT, UPDATE, DELETE ON commerce.product_media TO commerce_app;

ALTER TABLE commerce.products ADD COLUMN IF NOT EXISTS image_url VARCHAR(500) NULL;

INSERT INTO commerce.product_media (product_id, asset_id, position, is_primary, created_at)
SELECT a.product_id, a.id, a.position, (p.primary_asset_id = a.id), a.bound_at
FROM commerce.media_assets a
JOIN commerce.products p ON p.id = a.product_id
WHERE a.product_id IS NOT NULL AND a.position IS NOT NULL AND a.bound_at IS NOT NULL;

UPDATE commerce.products p
SET image_url = '/api/media/' || p.primary_asset_id::text
WHERE p.primary_asset_id IS NOT NULL;

ALTER TABLE commerce.products DROP CONSTRAINT IF EXISTS fk_product_primary_asset;
ALTER TABLE commerce.products DROP COLUMN IF EXISTS primary_asset_id;
ALTER TABLE commerce.media_assets DROP CONSTRAINT IF EXISTS ck_media_asset_binding;
ALTER TABLE commerce.media_assets DROP CONSTRAINT IF EXISTS fk_media_asset_product;
ALTER TABLE commerce.media_assets DROP CONSTRAINT IF EXISTS uq_media_asset_product_position;
ALTER TABLE commerce.media_assets DROP CONSTRAINT IF EXISTS uq_media_asset_product_id;
DROP INDEX IF EXISTS commerce.ix_media_asset_product_position;
ALTER TABLE commerce.media_assets DROP COLUMN IF EXISTS product_id,
    DROP COLUMN IF EXISTS position, DROP COLUMN IF EXISTS bound_at;

DELETE FROM commerce.flyway_schema_history WHERE version IN ('021', '022');
"""


def run_sql(url: str, user: str, password: str, sql: str) -> str:
    env = {"PGPASSWORD": password, "PATH": os.environ.get("PATH", "")}
    result = subprocess.run(
        ["psql", url, "-U", user, "-At", "-v", "ON_ERROR_STOP=1", "-c", sql],
        capture_output=True, text=True, env=env,
    )
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip().splitlines()[-1] if result.stderr.strip() else "PSQL_FAILED")
    return result.stdout.strip()


def main() -> int:
    parser = argparse.ArgumentParser(description="商品图片模型反向转换（默认 dry-run）")
    parser.add_argument("--url", required=True)
    parser.add_argument("--user", required=True)
    parser.add_argument("--password", required=True)
    parser.add_argument("--expected-database", required=True)
    parser.add_argument("--expected-user", default="commerce_migrator")
    parser.add_argument("--dry-run", action="store_true", default=True)
    parser.add_argument("--execute", action="store_true")
    args = parser.parse_args()

    try:
        database = run_sql(args.url, args.user, args.password, "SELECT current_database()")
        current_user = run_sql(args.url, args.user, args.password, "SELECT current_user")
        version = run_sql(args.url, args.user, args.password,
                          "SELECT MAX(version)::text FROM commerce.flyway_schema_history")
        if database != args.expected_database or current_user != args.expected_user:
            raise ValueError("TARGET_IDENTITY_MISMATCH")
        if version not in ("21", "22", "021", "022"):
            raise ValueError("UNSUPPORTED_MIGRATION_VERSION:" + version)
        if args.dry_run and not args.execute:
            print(json.dumps({"status": "DRY_RUN", "database": database, "version": version,
                              "targetVersion": "19", "statementCount": len(REVERSE_SQL.split(";"))}))
            return 0
        report = run_sql(args.url, args.user, args.password, "BEGIN; " + REVERSE_SQL + " COMMIT;")
        print(json.dumps({"status": "COMPLETED", "database": database,
                          "fromVersion": version, "targetVersion": "19", "output": report}))
        return 0
    except (ValueError, RuntimeError) as failure:
        print(json.dumps({"status": "FAILED", "reason": str(failure)}))
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
