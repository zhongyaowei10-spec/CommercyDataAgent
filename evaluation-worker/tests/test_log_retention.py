"""Worker 运行日志 14 天/容量清理与 DEBUG 租约测试。"""

import os

import pytest

from commerce_evaluation.observability import cleanup_logs, debug_lease_active

NOW = 1798125600.0  # 2026-12-24T10:00:00Z


def _write(path, size, modified):
    with open(path, "wb") as handle:
        handle.write(b"x" * size)
    os.utime(path, (modified, modified))
    return path


def test_cleanup_respects_age_budget_and_foreign_files(tmp_path):
    archive = tmp_path / "archive"
    archive.mkdir()
    _write(tmp_path / "commerce-evaluation-worker.jsonl", 40, NOW)
    _write(archive / "commerce-evaluation-worker.2026-12-20.0.jsonl.gz", 50, NOW - 4 * 86400)
    expired = _write(archive / "commerce-evaluation-worker.jsonl.1", 60, NOW - 20 * 86400)
    foreign = _write(archive / "other-project.jsonl", 80, NOW - 30 * 86400)

    result = cleanup_logs(str(tmp_path), now=NOW, max_bytes=1024 * 1024 * 1024)

    assert result["healthy"] is True
    assert result["deletedCount"] == 1
    assert not expired.exists()
    assert foreign.exists()
    assert result["rejectedForeign"] == 1


def test_capacity_overflow_deletes_oldest_first(tmp_path):
    archive = tmp_path / "archive"
    archive.mkdir()
    _write(tmp_path / "commerce-evaluation-worker.jsonl", 20, NOW)
    oldest = _write(archive / "commerce-evaluation-worker.jsonl.3", 90, NOW - 3 * 86400)
    middle = _write(archive / "commerce-evaluation-worker.jsonl.2", 90, NOW - 2 * 86400)
    newest = _write(archive / "commerce-evaluation-worker.jsonl.1", 90, NOW - 86400)

    result = cleanup_logs(str(tmp_path), now=NOW, max_bytes=200)

    assert result["healthy"] is True
    assert not oldest.exists()
    assert not middle.exists()
    assert newest.exists()
    assert result["retainedBytes"] <= 180


def test_symbolic_link_and_missing_directory_are_rejected(tmp_path):
    assert cleanup_logs(str(tmp_path / "missing"), now=NOW)["healthy"] is False
    link = tmp_path / "link-dir"
    try:
        link.symlink_to(tmp_path, target_is_directory=True)
    except OSError:
        pytest.skip("symbolic link creation requires privilege")
    assert cleanup_logs(str(link), now=NOW)["healthy"] is False


def test_debug_lease_expires_and_invalid_values_are_rejected():
    assert debug_lease_active("2099-01-01T00:00:00Z") is True
    assert debug_lease_active("2020-01-01T00:00:00Z") is False
    assert debug_lease_active("not-a-date") is False
    assert debug_lease_active("") is False
