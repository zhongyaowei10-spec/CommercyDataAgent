#!/usr/bin/env python3
"""商品主库与本地图片卷的配对备份、目标校验与缺图核对（版本化）。

用法：
  storefront-media-backup.py backup --container NAME --database DB --media-dir DIR --out DIR
  storefront-media-backup.py check-target --container NAME --database DB
  storefront-media-backup.py verify --manifest FILE --media-dir DIR
  storefront-media-backup.py restore --container NAME --database DB --dump FILE
      --manifest FILE --media-dir SRC --out-media-dir DST [--allow-legacy-restore]

manifest 显式记录 Flyway 迁移版本与图片模型；旧版备份仅在隔离目标恢复后执行 V021/V022 升级。
"""

import argparse
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

CURRENT_TABLES = ('accounts', 'products', 'media_assets', 'orders', 'cart_items')
LEGACY_TABLES = ('accounts', 'products', 'media_assets', 'product_media', 'orders', 'cart_items')
MIN_CURRENT_MIGRATION = 22


def run(cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def psql(container, database, sql):
    return run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", container,
                "psql", "-U", "commerce_bootstrap", "-d", database, "-Atc", sql]).stdout.strip()


def migration_version(container, database):
    value = psql(container, database,
                 "SELECT COALESCE(MAX(version),'0') FROM commerce.flyway_schema_history")
    return value.lstrip('0') or '0'


def image_model(container, database):
    if psql(container, database, "SELECT to_regclass('commerce.product_media')") != '':
        return 'LEGACY_V020'
    if psql(container, database,
            "SELECT count(*) FROM information_schema.columns "
            "WHERE table_schema='commerce' AND table_name='products' AND column_name='primary_asset_id'") == '1':
        return 'FLAT_V022'
    return 'UNKNOWN'


def business_table_count(container, database):
    return int(psql(container, database,
        "SELECT count(*) FROM information_schema.tables "
        "WHERE table_schema='commerce' AND table_name IN "
        "('accounts','products','media_assets','product_media','orders','cart_items');") or "0")


def assert_media_files(manifest, media_dir):
    media = Path(media_dir)
    missing = []
    mismatched = []
    for name, expected in manifest["media"].items():
        path = media / name
        if not path.is_file():
            missing.append(name)
        elif sha256(path) != expected:
            mismatched.append(name)
    if missing or mismatched:
        raise SystemExit(f"图片核对失败：missing={missing} mismatched={mismatched}")
    return len(manifest["media"])


def cmd_backup(args):
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    dump = out / f"{args.database}.dump"
    if dump.exists():
        raise SystemExit(f"备份文件已存在，拒绝覆盖：{dump}")
    version = migration_version(args.container, args.database)
    model = image_model(args.container, args.database)
    run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", args.container,
         "pg_dump", "-U", "commerce_bootstrap", "-d", args.database, "-Fc", "-f", "/tmp/storefront-backup.dump"])
    run(["docker", "cp", f"{args.container}:/tmp/storefront-backup.dump", str(dump)])
    run(["docker", "exec", args.container, "rm", "-f", "/tmp/storefront-backup.dump"])

    media = Path(args.media_dir)
    if not media.is_dir():
        raise SystemExit(f"图片目录不存在：{media}")
    target = out / "media"
    target.mkdir(exist_ok=True)
    files = {}
    for item in sorted(media.iterdir()):
        if item.is_file():
            shutil.copy2(item, target / item.name)
            files[item.name] = sha256(target / item.name)
    manifest = {
        "container": args.container, "database": args.database,
        "migrationVersion": version, "imageModel": model,
        "dump": dump.name, "dumpSha256": sha256(dump), "media": files,
    }
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(manifest, ensure_ascii=False, indent=2))


def cmd_check_target(args):
    count = business_table_count(args.container, args.database)
    if count > 0:
        raise SystemExit(f"恢复目标 {args.database} 已包含 {count} 张业务表，拒绝覆盖。")
    print(f"目标 {args.database} 为空库，允许恢复。")


def cmd_verify(args):
    manifest = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
    count = assert_media_files(manifest, args.media_dir)
    print(f"图片核对通过：{count} 个文件摘要一致；迁移版本={manifest.get('migrationVersion', 'LEGACY')}。")


def cmd_restore(args):
    count = business_table_count(args.container, args.database)
    if count > 0:
        raise SystemExit(f"恢复目标 {args.database} 非空，拒绝覆盖。")
    manifest = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
    version = manifest.get("migrationVersion", "0").lstrip('0') or '0'
    if version.isdigit() and int(version) < MIN_CURRENT_MIGRATION:
        if not args.allow_legacy_restore:
            raise SystemExit("旧版备份只允许在隔离目标使用 --allow-legacy-restore 恢复，随后执行 V021/V022 升级。")
    dump = Path(args.dump)
    if sha256(dump) != manifest["dumpSha256"]:
        raise SystemExit("数据库备份摘要不符，拒绝恢复。")
    run(["docker", "cp", str(dump), f"{args.container}:/tmp/storefront-restore.dump"])
    run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", args.container,
         "pg_restore", "-U", "commerce_bootstrap", "-d", args.database, "--no-owner", "--no-acl",
         "/tmp/storefront-restore.dump"])
    run(["docker", "exec", args.container, "rm", "-f", "/tmp/storefront-restore.dump"])
    # 角色是集群级，但 schema/表授权是库级；恢复目标需要重建 commerce_app 的受控授权。
    run(["docker", "exec", "-e", "PGPASSWORD=bootstrap-test", args.container,
         "psql", "-U", "commerce_bootstrap", "-d", args.database, "-c",
         "GRANT USAGE ON SCHEMA commerce, knowledge, evaluation, analytics_query TO commerce_app; "
         "GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA commerce, knowledge, evaluation TO commerce_app; "
         "GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA commerce, knowledge, evaluation TO commerce_app;"])
    out = Path(args.out_media_dir)
    out.mkdir(parents=True, exist_ok=True)
    for item in sorted(Path(args.media_dir).iterdir()):
        if item.is_file():
            shutil.copy2(item, out / item.name)
    assert_media_files(manifest, out)
    if version.isdigit() and int(version) >= MIN_CURRENT_MIGRATION:
        counts = psql(args.container, args.database,
            "SELECT (SELECT count(*) FROM commerce.media_assets), "
            "(SELECT count(*) FROM commerce.products), "
            "(SELECT count(*) FROM commerce.orders), "
            "(SELECT count(*) FROM commerce.media_assets WHERE product_id IS NOT NULL), "
            "(SELECT count(*) FROM commerce.products WHERE primary_asset_id IS NOT NULL);")
        print(f"恢复完成（V022）：media_assets/products/orders/bound/primary = {counts}")
    else:
        counts = psql(args.container, args.database,
            "SELECT (SELECT count(*) FROM commerce.media_assets), "
            "(SELECT count(*) FROM commerce.product_media), "
            "(SELECT count(*) FROM commerce.orders);")
        print(f"旧版恢复完成（待 V021/V022 升级）：media_assets/product_media/orders = {counts}")


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("backup")
    for option in ("container", "database", "media-dir", "out"):
        p.add_argument("--" + option, required=True)
    p.set_defaults(func=cmd_backup)
    p = sub.add_parser("check-target")
    for option in ("container", "database"):
        p.add_argument("--" + option, required=True)
    p.set_defaults(func=cmd_check_target)
    p = sub.add_parser("verify")
    for option in ("manifest", "media-dir"):
        p.add_argument("--" + option, required=True)
    p.set_defaults(func=cmd_verify)
    p = sub.add_parser("restore")
    for option in ("container", "database", "dump", "manifest", "media-dir", "out-media-dir"):
        p.add_argument("--" + option, required=True)
    p.add_argument("--allow-legacy-restore", action="store_true")
    p.set_defaults(func=cmd_restore)
    args = parser.parse_args()
    args.media_dir = getattr(args, "media_dir", None)
    args.out_media_dir = getattr(args, "out_media_dir", None)
    args.func(args)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as failure:
        sys.exit(f"命令失败：{failure.cmd} -> {failure.stderr.strip()}")
