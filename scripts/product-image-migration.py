#!/usr/bin/env python3
"""商品图片模型受控迁移入口（阶段化，默认只读预检）。

禁止将扩展与收缩一次应用到仍有旧应用写入的数据库；所有阶段均须指定明确项目、
数据库、迁移身份和媒体目录。1.1 仅开放只读 preflight，后续阶段由显式门控开启。
"""

import argparse
import base64
import hashlib
import json
import subprocess
import sys
from pathlib import Path

ALLOWED_PHASES = ("preflight",)
SUPPORTED_MIGRATION_VERSIONS = ("V020", "V021", "V022")


def psql(url: str, user: str, password: str, sql: str, container: str | None = None) -> list[str]:
    env = {"PGPASSWORD": password, "PATH": __import__("os").environ.get("PATH", "")}
    base = ["docker", "exec", "-i", "-e", f"PGPASSWORD={password}", container, "psql"] if container else ["psql"]
    result = subprocess.run(
        base + [url, "-U", user, "-At", "-F", "|", "-v", "ON_ERROR_STOP=1", "-c", sql],
        capture_output=True, text=True, env=env, check=True,
    )
    return [line for line in result.stdout.splitlines() if line.strip()]


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def preflight(url: str, user: str, password: str, media_directory: str,
              container: str | None = None) -> dict:
    products = psql(url, user, password,
                    "SELECT id, COALESCE(image_url,''), revision FROM commerce.products ORDER BY id",
                    container=container)
    links = psql(url, user, password,
                 "SELECT product_id, asset_id, position, is_primary, created_at::text "
                 "FROM commerce.product_media ORDER BY product_id, position, asset_id",
                 container=container)
    assets = psql(url, user, password,
                  "SELECT id, object_key, sha256, status FROM commerce.media_assets ORDER BY id",
                  container=container)
    transactions = psql(url, user, password,
                        "SELECT 'orders=' || count(*) || ':' || COALESCE(SUM(total_amount),0) FROM commerce.orders",
                        container=container)

    product_map = {}
    for line in products:
        pid, image_url, revision = line.split("|", 2)
        product_map[int(pid)] = ("" if image_url == "" else image_url, int(revision))
    asset_map = {}
    for line in assets:
        aid, key, digest, status = line.split("|", 3)
        asset_map[int(aid)] = (key, digest, status)

    issues = []
    by_product = {}
    linked = set()
    positions = set()
    for line in links:
        pid, aid, position, primary, created = line.split("|", 4)
        pid, aid, position, is_primary = int(pid), int(aid), int(position), primary == "t"
        if pid not in product_map:
            issues.append(f"ORPHAN_PRODUCT:product={pid},asset={aid}")
        if aid not in asset_map:
            issues.append(f"ORPHAN_ASSET:product={pid},asset={aid}")
        elif asset_map[aid][2] != "READY_BOUND":
            issues.append(f"LINK_STATUS_MISMATCH:asset={aid},status={asset_map[aid][2]}")
        if position < 0 or position > 9:
            issues.append(f"POSITION_OUT_OF_RANGE:product={pid},position={position}")
        if aid in linked:
            issues.append(f"DUPLICATE_ASSET_LINK:asset={aid}")
        linked.add(aid)
        if f"{pid}:{position}" in positions:
            issues.append(f"DUPLICATE_POSITION:product={pid},position={position}")
        positions.add(f"{pid}:{position}")
        by_product.setdefault(pid, []).append((aid, position, is_primary, created))

    for aid, (key, digest, status) in asset_map.items():
        if status == "READY_BOUND" and aid not in linked:
            issues.append(f"BOUND_WITHOUT_LINK:asset={aid}")
        if status != "DELETED":
            path = Path(media_directory) / key
            if not path.is_file():
                issues.append(f"MISSING_FILE:asset={aid},key={key}")
            elif sha256_file(path).lower() != digest.lower():
                issues.append(f"FILE_DIGEST_MISMATCH:asset={aid}")

    for pid, (image_url, revision) in product_map.items():
        items = by_product.get(pid, [])
        primaries = [aid for aid, _, primary, _ in items if primary]
        if items and len(primaries) != 1:
            issues.append(f"PRIMARY_COUNT_INVALID:product={pid},count={len(primaries)}")
        expected = f"/api/media/{primaries[0]}" if primaries else ""
        if image_url != expected:
            issues.append(f"URL_DIFFERENCE:product={pid},expected={expected or 'NULL'}")

    blocking = [item for item in issues if not item.startswith("URL_DIFFERENCE:")]
    return {
        "phase": "preflight",
        "ok": not blocking,
        "products": [{"id": pid, "revision": rev, "images": len(by_product.get(pid, []))}
                     for pid, (_, rev) in product_map.items()],
        "images": [{"productId": pid, "assetId": aid, "position": pos, "primary": primary, "boundAt": created}
                   for pid, items in by_product.items() for aid, pos, primary, created in items],
        "transactions": transactions,
        "issues": issues,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="商品图片模型阶段化迁移入口")
    parser.add_argument("--phase", choices=ALLOWED_PHASES, default="preflight")
    parser.add_argument("--url", required=True, help="PostgreSQL JDBC 之外的 libpq 连接串")
    parser.add_argument("--user", required=True, help="迁移身份或只读预检身份")
    parser.add_argument("--password", required=True)
    parser.add_argument("--media-directory", required=True)
    parser.add_argument("--psql-container", default="", help="可选：通过 docker exec 在容器内使用 psql")
    parser.add_argument("--report", default="", help="JSON 报告输出路径")
    args = parser.parse_args()

    if args.phase == "preflight":
        report = preflight(args.url, args.user, args.password, args.media_directory,
                           container=args.psql_container or None)
    else:
        report = {"phase": args.phase, "ok": False, "issues": ["PHASE_NOT_ENABLED"]}
    encoded = json.dumps(report, ensure_ascii=False, sort_keys=True)
    if args.report:
        Path(args.report).write_text(encoded + "\n", encoding="utf-8")
    print(encoded)
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
