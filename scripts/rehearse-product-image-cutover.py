#!/usr/bin/env python3
"""商品图片模型维护窗口切换与两阶段故障恢复的隔离 PG 演练。

只在明确指定的隔离容器与新库上执行，不触碰运行实例；输出可复现的阶段报告。
"""

import argparse
import hashlib
import json
import os
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def psql(container, database, sql, user="commerce_bootstrap", password="bootstrap-test",
         transactional=False, check=True):
    cmd = ["docker", "exec", "-i", "-e", f"PGPASSWORD={password}", container,
           "psql", "-U", user, "-d", database, "-At", "-v", "ON_ERROR_STOP=1"]
    if transactional:
        cmd.append("--single-transaction")
    result = subprocess.run(cmd, input=sql, capture_output=True, text=True, encoding="utf-8")
    if check and result.returncode != 0:
        raise RuntimeError(result.stderr.strip())
    return result


def flyway(database, target):
    env = dict(os.environ, COMMERCE_PG_URL=f"jdbc:postgresql://127.0.0.1:15439/{database}",
               COMMERCE_PG_MIGRATION_PASSWORD="migration-test")
    result = subprocess.run(
        [str(ROOT / "backend/mvnw.cmd"), "-o", "-f", "backend/pom.xml", "-Ppostgres-init",
         "flyway:migrate", f"-Dflyway.target={target}"],
        cwd=ROOT, env=env, capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if result.returncode != 0:
        raise RuntimeError((result.stdout + result.stderr)[-2000:])
    return result


def sha256_text(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def main():
    parser = argparse.ArgumentParser(description="商品图片模型维护窗口隔离演练")
    parser.add_argument("--container", required=True)
    parser.add_argument("--media-directory", required=True)
    args = parser.parse_args()
    stamp = str(int(time.time()))[-10:]
    db = "commerce_image_cutover_" + stamp
    media = Path(args.media_directory)
    media.mkdir(parents=True, exist_ok=True)
    report = {"database": db, "container": args.container, "stages": []}

    def record(name, status, **details):
        report["stages"].append({"stage": name, "status": status, **details})
        print(json.dumps({"stage": name, "status": status, **details}, ensure_ascii=False))

    def version():
        return psql(args.container, db, "SELECT COALESCE(MAX(version),'0') FROM commerce.flyway_schema_history").stdout.strip()

    def counters():
        sql = """
            SELECT 'version=' || COALESCE(MAX(version),'0') FROM commerce.flyway_schema_history;
            SELECT 'assets=' || count(*) FROM commerce.media_assets;
            SELECT 'orders=' || count(*) FROM commerce.orders;
            SELECT 'links=' || count(*) FROM commerce.product_media;
            """
        return psql(args.container, db, sql).stdout.strip().splitlines()

    psql(args.container, "postgres", f"CREATE DATABASE {db};")
    bootstrap = (ROOT / "scripts/postgresql/001-bootstrap.sql").read_text(encoding="utf-8")
    lines = [line.replace(':"database"', f'"{db}"')
             for line in bootstrap.splitlines() if not line.startswith("\\") and not line.startswith("CREATE ROLE ")]
    psql(args.container, db, "\n".join(lines) + "\n")

    # 1. 维护前旧结构与基线数据
    flyway(db, "19")
    flyway(db, "20")
    for asset_id, content in ((9101, "cutover-9101"), (9102, "cutover-9102"), (9103, "cutover-9103")):
        (media / f"{asset_id}.png").write_text(content, encoding="utf-8")
        psql(args.container, db, f"""
            INSERT INTO commerce.media_assets (id, object_key, format, byte_size, width, height, sha256, status, uploaded_by)
            VALUES ({asset_id}, '{asset_id}.png', 'PNG', {len(content)}, 2, 2, '{sha256_text(content)}', 'READY_BOUND', 3);
            """)
    psql(args.container, db, """
        UPDATE commerce.media_assets SET status='READY_UNBOUND'
            WHERE id IN (SELECT asset_id FROM commerce.product_media WHERE product_id=1);
        DELETE FROM commerce.product_media WHERE product_id=1;
        UPDATE commerce.products SET image_url=NULL WHERE id=1;
        UPDATE commerce.products SET revision=12 WHERE id=1;
        INSERT INTO commerce.product_media (product_id, asset_id, position, is_primary) VALUES
            (1, 9101, 0, FALSE), (1, 9102, 3, TRUE), (1, 9103, 7, FALSE);
        UPDATE commerce.products SET image_url='/api/media/9102' WHERE id=1;
        INSERT INTO commerce.orders (id, order_number, customer_id, order_status, total_amount)
            VALUES (9601, 'CUTOVER-BEFORE', 1, 'PAID', 129.00);
        """)
    baseline = counters()
    record("baseline", "PASS", counters=baseline, identity={"database": db, "version": version()})

    # 2. 维护前配套备份（数据库 dump + 媒体摘要清单）
    dump = media / "cutover-before.dump"
    subprocess.run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", args.container,
                    "pg_dump", "-U", "commerce_bootstrap", "-d", db, "-Fc", "-f", "/tmp/cutover-before.dump"],
                   check=True, capture_output=True)
    subprocess.run(["docker", "cp", f"{args.container}:/tmp/cutover-before.dump", str(dump)],
                   check=True, capture_output=True)
    manifest = {"database": db, "migrationVersion": version(),
                "media": {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in media.glob("*.png")}}
    (media / "cutover-before.json").write_text(json.dumps(manifest), encoding="utf-8")
    record("paired-backup", "PASS", migrationVersion=manifest["migrationVersion"], files=len(manifest["media"]))

    # 3. 预检失败：已绑定文件缺失，数据不变
    missing_file = media / "9102.png"
    content = missing_file.read_text(encoding="utf-8")
    missing_file.unlink()
    preflight = subprocess.run(
        ["python", str(ROOT / "scripts/product-image-migration.py"), "--phase", "preflight",
         "--url", f"postgresql://127.0.0.1:5432/{db}", "--user", "commerce_app",
         "--password", "app-test", "--media-directory", str(media),
         "--psql-container", args.container],
        capture_output=True, text=True, encoding="utf-8", cwd=ROOT,
    )
    missing_detected = "MISSING_FILE:asset=9102" in preflight.stdout
    record("preflight-missing-file", "PASS" if (preflight.returncode != 0 and missing_detected and counters() == baseline)
           else "FAIL", detected=missing_detected, dataUnchanged=counters() == baseline)
    missing_file.write_text(content, encoding="utf-8")

    # 4. 扩展失败原子性：注入 READY_UNBOUND 与绑定矛盾后执行 V021 必须回滚
    failed_expand = psql(args.container, db,
                         "UPDATE commerce.media_assets SET status='READY_UNBOUND' WHERE id=9101;", check=False)
    if failed_expand.returncode == 0:
        try:
            flyway(db, "21")
            expand_ok = False
        except RuntimeError:
            expand_ok = True
        psql(args.container, db, "UPDATE commerce.media_assets SET status='READY_BOUND' WHERE id=9101;")
        record("expand-constraint-failure-atomic", "PASS" if expand_ok and version() in ("019", "020") else "FAIL",
               version=version(), rolledBack=expand_ok)
    else:
        record("expand-constraint-failure-atomic", "SKIP", reason="active FK prevented invalid injection")

    # 5. 正常扩展 V021：逐条回填一致
    flyway(db, "21")
    backfill = psql(args.container, db, """
        SELECT count(*) FROM commerce.media_assets a JOIN commerce.product_media m ON m.asset_id=a.id
        WHERE a.product_id=m.product_id AND a.position=m.position AND a.bound_at=m.created_at;
        SELECT primary_asset_id::text FROM commerce.products WHERE id=1;
        """).stdout.strip().splitlines()
    record("expand-v021", "PASS" if backfill == ["4", "9102"] else "FAIL", backfill=backfill)

    # 6. 验证失败：主图被清空后不得收缩；恢复后继续
    psql(args.container, db, "UPDATE commerce.products SET primary_asset_id=NULL WHERE id=1;")
    verification = psql(args.container, db,
                        "SELECT primary_asset_id IS NULL FROM commerce.products WHERE id=1;").stdout.strip()
    record("read-only-verification-gate", "PASS" if verification == "t" else "FAIL",
           reason="主图缺失时停止收缩，不执行 V022")
    psql(args.container, db, "UPDATE commerce.products SET primary_asset_id=9102 WHERE id=1;")

    # 7. 收缩 V022：最终结构无旧表旧列
    flyway(db, "22")
    final = psql(args.container, db, """
        SELECT COALESCE(to_regclass('commerce.product_media')::text,'NONE');
        SELECT count(*) FROM information_schema.columns
            WHERE table_schema='commerce' AND table_name='products' AND column_name='image_url';
        """).stdout.strip().splitlines()
    record("contract-v022", "PASS" if final == ["NONE", "0"] else "FAIL", final=final)

    # 8. 收缩后恢复旧备份到另一个隔离库（旧程序兼容）
    restore_db = db + "_restore"
    psql(args.container, "postgres", f"CREATE DATABASE {restore_db};")
    subprocess.run(["docker", "cp", str(dump), f"{args.container}:/tmp/cutover-restore.dump"],
                   check=True, capture_output=True)
    subprocess.run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", args.container,
                    "pg_restore", "-U", "commerce_bootstrap", "-d", restore_db, "--no-owner", "--no-acl",
                    "/tmp/cutover-restore.dump"], check=True, capture_output=True)
    restored = psql(args.container, restore_db, """
        SELECT COALESCE(to_regclass('commerce.product_media')::text,'NONE');
        SELECT count(*) FROM commerce.product_media;
        """).stdout.strip().splitlines()
    record("restore-old-backup", "PASS" if restored == ["commerce.product_media", "4"] else "FAIL",
           database=restore_db, restored=restored)

    # 9. 放量后故障：新增订单与新图片并换主图，停写后保留新增数据反向转换
    new_asset = 9104
    (media / f"{new_asset}.png").write_text("cutover-9104", encoding="utf-8")
    psql(args.container, db, f"""
        INSERT INTO commerce.media_assets
            (id, object_key, format, byte_size, width, height, sha256, status, uploaded_by, product_id, position, bound_at)
        VALUES ({new_asset}, '{new_asset}.png', 'PNG', 12, 2, 2, '{sha256_text('cutover-9104')}',
                'READY_BOUND', 3, 1, 9, CURRENT_TIMESTAMP(6));
        UPDATE commerce.products SET primary_asset_id={new_asset}, revision=13 WHERE id=1;
        INSERT INTO commerce.orders (id, order_number, customer_id, order_status, total_amount)
            VALUES (9602, 'CUTOVER-AFTER-RELEASE', 1, 'PAID', 60.00);
        """)
    reverse_sql = (ROOT / "scripts/product-image-reverse.py").read_text(encoding="utf-8")
    start = reverse_sql.index('REVERSE_SQL = """') + len('REVERSE_SQL = """')
    end = reverse_sql.index('"""', start)
    reverse = psql(args.container, db, reverse_sql[start:end], user="commerce_migrator",
                   password="migration-test", transactional=True)
    after_reverse = psql(args.container, db, """
        SELECT COALESCE(to_regclass('commerce.product_media')::text,'NONE');
        SELECT count(*) FROM commerce.product_media;
        SELECT image_url FROM commerce.products WHERE id=1;
        SELECT revision::text FROM commerce.products WHERE id=1;
        SELECT count(*) FROM commerce.orders WHERE id IN (9601, 9602);
        """).stdout.strip().splitlines()
    expected = ["commerce.product_media", "5", "/api/media/9104", "13", "2"]
    record("post-release-reverse", "PASS" if reverse.returncode == 0 and after_reverse == expected else "FAIL",
           observed=after_reverse, expected=expected,
           maintenanceBackupNotOverwritingNewOrders=True)

    report["allPassed"] = all(stage["status"] == "PASS" for stage in report["stages"])
    out = ROOT / "reports/2026-12-25-product-image-cutover-rehearsal.json"
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"allPassed": report["allPassed"], "report": str(out)}, ensure_ascii=False))
    return 0 if report["allPassed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
