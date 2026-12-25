#!/usr/bin/env python3
"""受控运行日志清理入口：只操作本项目约定日志目录，支持 dry-run 与错误目标拒绝。"""

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "evaluation-worker" / "src"))
from commerce_evaluation.observability import cleanup_logs  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description="清理本项目运行日志归档")
    parser.add_argument("--directory", default="/var/lib/commerce/logs")
    parser.add_argument("--days", type=int, default=14)
    parser.add_argument("--max-bytes", type=int, default=1073741824)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    result = cleanup_logs(
        args.directory,
        retention_days=args.days,
        max_bytes=args.max_bytes,
        dry_run=args.dry_run,
    )
    print(json.dumps(result, ensure_ascii=False, sort_keys=True))
    return 0 if result["healthy"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
