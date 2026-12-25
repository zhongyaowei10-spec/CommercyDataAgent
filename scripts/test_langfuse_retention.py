"""受控 Langfuse 保留脚本的范围与 dry-run 边界测试（不替代真实接收端验收）。"""

import argparse
import json
import sys
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

import importlib.util
import io

_SCRIPT = Path(__file__).resolve().parent / "langfuse-retention.py"
_SPEC = importlib.util.spec_from_file_location("langfuse_retention", _SCRIPT)
retention = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(retention)


class _Response:
    def __init__(self, status, payload=None):
        self.status = status
        self.body = io.BytesIO(json.dumps(payload).encode()) if payload is not None else None

    def read(self, *args):
        return self.body.read(*args) if self.body else b'{}'

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False


def args(**overrides):
    values = {
        "base_url": "https://langfuse.example",
        "public_key": "pk-lf-test",
        "secret_key": "sk-lf-test",
        "project_id": "commerce-obs",
        "mode": "metadata",
        "older_than_days": 30,
        "dry_run": True,
        "execute": False,
    }
    values.update(overrides)
    return argparse.Namespace(**values)


class RetentionScriptTest(unittest.TestCase):
    def setUp(self):
        old = (datetime.now(timezone.utc) - timedelta(days=45)).isoformat()
        recent = (datetime.now(timezone.utc) - timedelta(days=2)).isoformat()
        self.traces = [
            {"id": "t-old", "projectId": "commerce-obs", "timestamp": old},
            {"id": "t-recent", "projectId": "commerce-obs", "timestamp": recent},
            {"id": "t-other", "projectId": "other-project", "timestamp": old},
        ]

    def test_dry_run_selects_only_expired_project_traces_without_delete(self):
        calls = []

        def opener(request, timeout=5):
            calls.append(request)
            return _Response(200)

        report = retention.run(args(), opener=opener, traces=self.traces)
        self.assertEqual(report["status"], "DRY_RUN")
        self.assertEqual(report["candidateTraceIds"], ["t-old"])
        self.assertEqual(calls, [])

    def test_rejects_short_retention_foreign_project_and_wildcard_path(self):
        with self.assertRaises(ValueError):
            retention.run(args(older_than_days=7), traces=self.traces)
        with self.assertRaises(ValueError):
            retention.plan_retention("", "metadata", 30, self.traces)
        with self.assertRaises(ValueError):
            retention.build_request("https://langfuse.example", "/api/public/projects/*/all", "pk", "sk")

    def test_plain_http_remote_and_redirect_targets_are_rejected(self):
        for target in ("http://remote.example", "https://user:password@host", "https://host?token=x"):
            with self.assertRaises(ValueError):
                retention.build_request(target, "/api/public/traces/t-old", "pk", "sk")

    def test_missing_project_identity_fails_before_deleting(self):
        with self.assertRaises(ValueError):
            retention.run(args(dry_run=False, execute=True), opener=lambda *a, **k: _Response(200), traces=self.traces)

    def test_execute_deletes_only_plan_and_reports_failures(self):
        deleted = []

        def opener(request, timeout=5):
            if request.full_url.endswith('/api/public/projects'):
                return _Response(200, {"data": [{"id": "commerce-obs"}]})
            deleted.append(request.full_url)
            return _Response(200 if request.full_url.endswith("t-old") else 500)

        report = retention.run(args(dry_run=False, execute=True), opener=opener, traces=self.traces)
        self.assertEqual(report["deleted"], 1)
        self.assertEqual(report["failed"], 0)
        self.assertEqual(deleted, ["https://langfuse.example/api/public/traces/t-old"])


if __name__ == "__main__":
    unittest.main()
