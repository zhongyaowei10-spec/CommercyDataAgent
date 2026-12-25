#!/usr/bin/env python3
"""受控 Langfuse 观测保留运维入口（默认 dry-run）。

仅在已用真实 Langfuse 实例核验项目级保留或官方删除 API 后，才允许 --execute；
禁止共享实例全局 TTL、ClickHouse TTL 或对象存储桶操作，禁止删除其他项目或
datasets/prompts。本脚本不替代真实接收端验收。
"""

import argparse
import base64
import json
import sys
import urllib.error
import urllib.request
import urllib.parse
import os
from datetime import datetime, timedelta, timezone

ALLOWED_API_PREFIXES = ("/api/public/traces/", "/api/public/projects/")
MAX_DELETE_TRACES = 5000


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def build_request(base_url: str, path: str, public_key: str, secret_key: str, method: str = "GET"):
    target = urllib.parse.urlsplit(base_url)
    if (target.scheme not in ("https", "http") or not target.hostname
            or target.username or target.password or target.query or target.fragment
            or target.path not in ("", "/")
            or (target.scheme == "http" and target.hostname not in ("localhost", "127.0.0.1", "::1"))):
        raise ValueError("INVALID_ENDPOINT")
    if any(c in public_key + secret_key for c in "\r\n"):
        raise ValueError("INVALID_CREDENTIALS")
    if path != "/api/public/projects" and not path.startswith(ALLOWED_API_PREFIXES):
        raise ValueError("PATH_NOT_ALLOWED")
    parts = path.strip("/").split("/")
    if path == "/api/public/projects":
        identifier = "projects"
    elif len(parts) != 4 or parts[:2] != ["api", "public"] or parts[2] not in ("traces", "projects"):
        raise ValueError("PATH_NOT_ALLOWED")
    else:
        identifier = parts[3]
    if not identifier or not all(c.isalnum() or c in "_.-" for c in identifier):
        raise ValueError("PATH_NOT_ALLOWED")
    url = base_url.rstrip("/") + path
    token = base64.b64encode((public_key + ":" + secret_key).encode("utf-8")).decode("ascii")
    return urllib.request.Request(url, method=method, headers={"Authorization": "Basic " + token})


def plan_retention(project_id: str, mode: str, older_than_days: int, traces: list[dict]) -> dict:
    if not project_id or not all(c.isalnum() or c in "_.-" for c in project_id):
        raise ValueError("INVALID_PROJECT_ID")
    if mode not in ("metadata", "debug"):
        raise ValueError("INVALID_MODE")
    expected_days = 30 if mode == "metadata" else 7
    if older_than_days < expected_days:
        raise ValueError("RETENTION_TOO_SHORT")
    cutoff = datetime.now(timezone.utc) - timedelta(days=older_than_days)
    selected = []
    for trace in traces[:MAX_DELETE_TRACES]:
        if trace.get("projectId") != project_id:
            continue
        timestamp = trace.get("timestamp")
        if not isinstance(timestamp, str):
            continue
        try:
            created = datetime.fromisoformat(timestamp.replace("Z", "+00:00"))
        except ValueError:
            continue
        if created.tzinfo is not None and created < cutoff:
            selected.append(trace.get("id"))
    return {
        "projectId": project_id,
        "mode": mode,
        "olderThanDays": older_than_days,
        "cutoff": cutoff.isoformat(),
        "candidateCount": len(selected),
        "candidateTraceIds": selected,
    }


def run(args, opener=None, traces=None) -> dict:
    """opener 可注入用于测试；生产默认使用标准库 urlopen。"""
    opener = opener or urllib.request.build_opener(NoRedirect()).open
    plan = plan_retention(args.project_id, args.mode, args.older_than_days, traces or [])
    result = {**plan, "dryRun": args.dry_run, "deleted": 0, "failed": 0, "reasonCodes": []}
    if args.dry_run:
        result["status"] = "DRY_RUN"
        return result
    if not args.execute:
        raise ValueError("EXECUTION_NOT_CONFIRMED")
    # 核验密钥实际归属，不能用调用者提供的 projectId 代替接收端授权。
    project_request = build_request(args.base_url, "/api/public/projects",
                                    args.public_key, args.secret_key)
    with opener(project_request, timeout=5) as response:
        if not hasattr(response, "read"):
            raise ValueError("PROJECT_IDENTITY_UNVERIFIED")
        projects = json.load(response).get("data", [])
    if len(projects) != 1 or projects[0].get("id") != args.project_id:
        raise ValueError("PROJECT_MISMATCH")
    request_opener = lambda req, timeout=5: opener(req, timeout=timeout)
    for trace_id in plan["candidateTraceIds"]:
        if not trace_id or not all(c.isalnum() or c in "_.-" for c in trace_id):
            result["failed"] += 1
            result["reasonCodes"].append("INVALID_TRACE_ID")
            continue
        request = build_request(args.base_url, "/api/public/traces/" + trace_id,
                                args.public_key, args.secret_key, "DELETE")
        try:
            with request_opener(request) as response:
                if 200 <= response.status < 300:
                    result["deleted"] += 1
                else:
                    result["failed"] += 1
                    result["reasonCodes"].append("HTTP_" + str(response.status))
        except urllib.error.HTTPError as failure:
            result["failed"] += 1
            result["reasonCodes"].append("HTTP_" + str(failure.code))
        except Exception:
            result["failed"] += 1
            result["reasonCodes"].append("DELETE_UNAVAILABLE")
    # DELETE 接受不代表后台已清理；这里只报告受理，真实完成须另查原始事件存储。
    result["status"] = "ACCEPTED" if result["failed"] == 0 else "PARTIAL_FAILURE"
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="Langfuse 本项目观测保留清理")
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--public-key", default=os.environ.get("LANGFUSE_PUBLIC_KEY", ""))
    parser.add_argument("--secret-key", default=os.environ.get("LANGFUSE_SECRET_KEY", ""))
    parser.add_argument("--project-id", required=True)
    parser.add_argument("--mode", choices=("metadata", "debug"), default="metadata")
    parser.add_argument("--older-than-days", type=int, default=30)
    parser.add_argument("--traces-json", default="[]", help="已记录 trace 清单 JSON（离线校验用）")
    parser.add_argument("--dry-run", action="store_true", default=True)
    parser.add_argument("--execute", action="store_true", help="仅在真实接收端能力核验后使用")
    args = parser.parse_args()
    try:
        traces = json.loads(args.traces_json)
        args.dry_run = not args.execute
        report = run(args, traces=traces)
    except (ValueError, json.JSONDecodeError) as failure:
        print(json.dumps({"status": "REJECTED", "reason": str(failure)}))
        return 1
    print(json.dumps(report, ensure_ascii=False, sort_keys=True))
    return 0 if report["status"] != "PARTIAL_FAILURE" else 1


if __name__ == "__main__":
    raise SystemExit(main())
