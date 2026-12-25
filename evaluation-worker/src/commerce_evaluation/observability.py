"""评测 Worker 的关联载体、结构化日志白名单投影与出口过滤。

默认仅元数据：不记录问题、答案、上下文、claims、Judge 响应或任意异常正文。
关联通过 contextvars 传递，异步并发交错时彼此隔离，退出时在 finally 清理。
"""

from __future__ import annotations

from contextlib import asynccontextmanager
from contextvars import ContextVar
from dataclasses import dataclass, replace
import json
import logging
from pathlib import Path
import re
import secrets
import sys
import threading
import traceback
from typing import Any, Iterator, Mapping

MAX_ID_LENGTH = 100
MAX_EVENT_BYTES = 16384
MAX_STACK_FRAMES = 8
MAX_MESSAGE_LENGTH = 512
ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$")
HEX32_RE = re.compile(r"^[0-9a-f]{32}$")
HEX16_RE = re.compile(r"^[0-9a-f]{16}$")
TRACEPARENT_RE = re.compile(r"^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$")
ZERO_TRACE_ID = "00000000000000000000000000000000"
ZERO_SPAN_ID = "0000000000000000"

TRACEPARENT_HEADER = "traceparent"
TRUSTED_SOURCE_HEADER = "X-Commerce-Trusted-Source"

# 显式白名单：日志与导出投影只接受这些字段；不在表中的键直接拒绝。
LOG_FIELD_WHITELIST = frozenset({
    "timestamp", "service", "environment", "level", "event", "outcome", "durationMs",
    "errorCode", "requestId", "traceId", "spanId", "conversationId", "agentRunId",
    "evaluationRunId", "turnId", "sampleId", "attemptId", "retryOf", "sourceAttemptId",
    "nodeName", "nodeInvocationIndex", "route", "phase", "status", "reasonCode",
    "httpStatus", "version", "spaceId", "releaseVersion", "schemaVersion",
    "retrievalSource", "retrievalDomain", "retrievalMethod", "k", "resultCount",
    "rowCount", "truncated", "modelCallCount", "generationCount", "toolRoundCount",
    "toolCallCount", "repairCount", "usageInputTokens", "usageOutputTokens",
    "metricId", "metricVersion", "engineVersion", "judgeConfigHash", "scoreStatus",
    "message", "errorType", "stackFrames",
})

BUSINESS_ID_FIELDS = frozenset({
    "conversationId", "agentRunId", "evaluationRunId", "turnId", "sampleId",
    "attemptId", "retryOf", "sourceAttemptId",
})

BUSINESS_ID_ATTRIBUTE = {
    "conversationId": "conversation_id",
    "agentRunId": "agent_run_id",
    "evaluationRunId": "evaluation_run_id",
    "turnId": "turn_id",
    "sampleId": "sample_id",
    "attemptId": "attempt_id",
    "retryOf": "retry_of",
    "sourceAttemptId": "source_attempt_id",
}

EXPORT_ATTRIBUTE_WHITELIST = frozenset({
    "commerce.service", "commerce.environment", "commerce.event", "commerce.outcome",
    "commerce.error.code", "commerce.duration.ms", "commerce.request.id",
    "commerce.trace.id", "commerce.node.name", "commerce.node.invocation_index",
    "commerce.agent_run.id", "commerce.evaluation_run.id", "commerce.conversation.id",
    "commerce.turn.id", "commerce.sample.id", "commerce.attempt.id",
    "commerce.retry_of", "commerce.source_attempt.id", "commerce.route",
    "commerce.phase", "commerce.status", "commerce.reason.code",
    "commerce.metric.id", "commerce.metric.version", "commerce.engine.version",
    "commerce.judge_config.hash", "commerce.score.status", "commerce.model.call_count",
    "commerce.generation.count", "commerce.tool.round_count", "commerce.tool.call_count",
    "commerce.repair.count", "commerce.retrieval.source", "commerce.retrieval.domain",
    "commerce.retrieval.method", "commerce.space.id", "commerce.release.version",
    "commerce.schema.version", "commerce.result.count", "commerce.row.count",
    "commerce.truncated", "gen_ai.operation.name", "gen_ai.system", "gen_ai.request.model",
    "gen_ai.usage.input_tokens", "gen_ai.usage.output_tokens",
})

BLOCKED_EXPORT_PREFIXES = (
    "http.url", "http.request.header", "http.response.header", "http.query",
    "db.statement", "db.query.text", "db.system", "gen_ai.prompt", "gen_ai.completion",
    "gen_ai.system.message", "gen_ai.user.message", "gen_ai.assistant.message",
    "gen_ai.tool.message", "messaging.", "url.full", "server.address",
)


class RedactionError(ValueError):
    """投影或脱敏失败：调用方必须丢弃相应观测并输出安全降级事件，不得旁路输出原值。"""


@dataclass(frozen=True)
class Traceparent:
    trace_id: str
    parent_span_id: str
    trace_flags: str

    def as_header(self) -> str:
        return f"00-{self.trace_id}-{self.parent_span_id}-{self.trace_flags}"


@dataclass(frozen=True)
class Correlation:
    request_id: str
    trace_id: str
    span_id: str
    trace_flags: str = "00"
    parent_span_id: str | None = None
    evaluation_run_id: str | None = None
    sample_id: str | None = None
    attempt_id: str | None = None
    retry_of: str | None = None
    source_attempt_id: str | None = None

    def traceparent(self) -> str:
        return f"00-{self.trace_id}-{self.span_id}-{self.trace_flags}"

    def with_business_ids(self, values: Mapping[str, str]) -> Correlation:
        updates: dict[str, str | None] = {}
        for field, value in values.items():
            if field in BUSINESS_ID_ATTRIBUTE and valid_id(value):
                updates[BUSINESS_ID_ATTRIBUTE[field]] = value
        return replace(self, **updates)


_current_correlation: ContextVar[Correlation | None] = ContextVar(
    "commerce_observability_correlation", default=None
)


def valid_id(value: str | None) -> bool:
    return isinstance(value, str) and ID_RE.match(value) is not None


def valid_trace_id(value: str | None) -> bool:
    return isinstance(value, str) and HEX32_RE.match(value) is not None and value != ZERO_TRACE_ID


def valid_span_id(value: str | None) -> bool:
    return isinstance(value, str) and HEX16_RE.match(value) is not None and value != ZERO_SPAN_ID


def new_request_id() -> str:
    return secrets.token_hex(16)


def new_trace_id() -> str:
    return secrets.token_hex(16)


def new_span_id() -> str:
    return secrets.token_hex(8)


def extract_traceparent(headers: Mapping[str, str] | None) -> Traceparent | None:
    """只接受严格 W3C 00 头；缺失、非法、大小写异常或含换行均返回 None。"""
    if not headers:
        return None
    value = headers.get(TRACEPARENT_HEADER)
    if not isinstance(value, str) or len(value) != 55:
        return None
    match = TRACEPARENT_RE.match(value)
    if match is None:
        return None
    trace_id, parent_span_id, flags = match.group(1), match.group(2), match.group(3)
    if trace_id == ZERO_TRACE_ID or parent_span_id == ZERO_SPAN_ID:
        return None
    return Traceparent(trace_id, parent_span_id, flags)


def current_correlation() -> Correlation | None:
    return _current_correlation.get()


def inject_traceparent(headers: dict[str, str]) -> None:
    correlation = current_correlation()
    if correlation is not None:
        headers[TRACEPARENT_HEADER] = correlation.traceparent()


@asynccontextmanager
async def correlation_scope(
    headers: Mapping[str, str] | None = None,
    *,
    business_ids: Mapping[str, str] | None = None,
) -> Iterator[Correlation]:
    """建立一次评分/任务关联的 contextvars 作用域，退出时必然恢复原上下文。"""
    parent = extract_traceparent(headers)
    correlation = Correlation(
        request_id=new_request_id(),
        trace_id=parent.trace_id if parent else new_trace_id(),
        span_id=new_span_id(),
        trace_flags=parent.trace_flags if parent else "00",
        parent_span_id=parent.parent_span_id if parent else None,
    )
    if business_ids:
        correlation = correlation.with_business_ids(business_ids)
    token = _current_correlation.set(correlation)
    try:
        yield correlation
    finally:
        _current_correlation.reset(token)


def _safe_string(value: str, field: str) -> str:
    if len(value.encode("utf-8")) > MAX_EVENT_BYTES:
        raise RedactionError("EVENT_TOO_LARGE")
    for char in value:
        if ord(char) < 0x20 or ord(char) == 0x7f:
            raise RedactionError("CONTROL_CHARACTER")
    if field == "message" and len(value) > MAX_MESSAGE_LENGTH:
        raise RedactionError("MESSAGE_TOO_LARGE")
    return value


def safe_log_event(**fields: Any) -> str:
    """生成单行 JSON 日志事件；白名单外字段、控制字符、超长或异常正文直接拒绝。"""
    safe: dict[str, Any] = {}
    for key, value in fields.items():
        if key not in LOG_FIELD_WHITELIST:
            raise RedactionError("FIELD_NOT_ALLOWED")
        if value is None:
            continue
        if isinstance(value, bool):
            safe[key] = value
        elif isinstance(value, int):
            safe[key] = value
        elif isinstance(value, float):
            if value != value or value in (float("inf"), float("-inf")):
                raise RedactionError("INVALID_NUMBER")
            safe[key] = value
        elif isinstance(value, str):
            safe[key] = _safe_string(value, key)
        elif key == "stackFrames" and isinstance(value, list):
            safe[key] = [_safe_frame(frame) for frame in value[:MAX_STACK_FRAMES]]
        else:
            raise RedactionError("UNSUPPORTED_VALUE")
    encoded = json.dumps(safe, ensure_ascii=True, separators=(",", ":"), sort_keys=True)
    if len(encoded.encode("utf-8")) > MAX_EVENT_BYTES:
        raise RedactionError("EVENT_TOO_LARGE")
    return encoded


def _safe_frame(frame: Any) -> dict[str, Any]:
    if not isinstance(frame, dict) or set(frame) != {"method", "line"}:
        raise RedactionError("INVALID_STACK_FRAME")
    method = _safe_string(frame["method"], "stackFrames")
    line = frame["line"]
    if not isinstance(line, int) or isinstance(line, bool) or line < 1 or line > 1_000_000:
        raise RedactionError("INVALID_STACK_FRAME")
    if not valid_id(method):
        raise RedactionError("INVALID_STACK_FRAME")
    return {"method": method, "line": line}


def safe_exception_summary(error: BaseException, *, application_marker: str = "commerce_evaluation") -> dict[str, Any]:
    """只保留异常类型与应用栈帧方法/行号；不含异常消息、cause 正文或代码行文本。"""
    name = type(error).__name__
    if not valid_id(name):
        name = "Exception"
    frames = []
    for frame in traceback.extract_tb(error.__traceback__ or ()):
        if application_marker not in frame.filename:
            continue
        if not valid_id(frame.name):
            continue
        frames.append({"method": frame.name, "line": frame.lineno})
        if len(frames) >= MAX_STACK_FRAMES:
            break
    return {"errorType": name, "stackFrames": frames}


def filter_export_attributes(attributes: Mapping[str, Any]) -> dict[str, Any]:
    """OTLP 出口过滤：仅放行白名单属性，自动框架事件中的 query/header/SQL/正文一律剔除。"""
    result: dict[str, Any] = {}
    for key, value in attributes.items():
        if not isinstance(key, str) or key not in EXPORT_ATTRIBUTE_WHITELIST:
            continue
        if any(key.startswith(prefix) for prefix in BLOCKED_EXPORT_PREFIXES):
            continue
        if isinstance(value, bool) or isinstance(value, int):
            result[key] = value
        elif isinstance(value, float):
            if value == value and value not in (float("inf"), float("-inf")):
                result[key] = value
        elif isinstance(value, str):
            try:
                result[key] = _safe_string(value, key)
            except RedactionError:
                continue
    return result


class SafeJsonFormatter(logging.Formatter):
    """将 Worker 日志写成单行安全 JSON；不输出任意日志正文或第三方异常消息。

    只有形如静态事件名（如 score.completed）的消息才作为 event 放行；
    其余文本一律折叠为 worker.log，确保供应商输出与秘密探针不会进入运行日志。
    """

    def format(self, record: logging.LogRecord) -> str:
        correlation = current_correlation()
        message = record.getMessage()
        event = message.strip() if valid_id(message.strip()) else "worker.log"
        outcome = getattr(record, "commerce_outcome", "LOGGED")
        error_code = getattr(record, "commerce_error_code", None)
        if not valid_id(outcome):
            outcome = "LOGGED"
        if not valid_id(error_code):
            error_code = None
        fields: dict[str, Any] = {
            "timestamp": self.formatTime(record, datefmt="%Y-%m-%dT%H:%M:%S") + "Z",
            "service": "commerce-evaluation-worker",
            "environment": "evaluation",
            "level": record.levelname,
            "event": event,
            "outcome": outcome,
            "errorCode": error_code,
        }
        if correlation is not None:
            fields["requestId"] = correlation.request_id
            fields["traceId"] = correlation.trace_id
            fields["spanId"] = correlation.span_id
            for key, attribute in BUSINESS_ID_ATTRIBUTE.items():
                value = getattr(correlation, attribute, None)
                if value is not None:
                    fields[key] = value
        try:
            return safe_log_event(**fields)
        except RedactionError as failure:
            return safe_log_event(
                timestamp=self.formatTime(record, datefmt="%Y-%m-%dT%H:%M:%S") + "Z",
                service="commerce-evaluation-worker",
                environment="evaluation",
                level="ERROR",
                event="observability.redaction_failed",
                outcome="REJECTED",
                errorCode=str(failure),
            )


DEFAULT_LOG_DIRECTORY = "/var/lib/commerce/logs"
ACTIVE_WORKER_LOG = "commerce-evaluation-worker.jsonl"
WORKER_ARCHIVE_RE = re.compile(
    r"^commerce-evaluation-worker(\.jsonl\.[0-9]+|\.[0-9]{4}-[0-9]{2}-[0-9]{2}(\.[0-9]+)?\.jsonl(\.gz)?)$"
)
LOG_RETENTION_DAYS = 14
LOG_MAX_BYTES = 1024 * 1024 * 1024
ACTIVE_FILE_MAX_BYTES = 20 * 1024 * 1024
CLEANUP_INTERVAL_SECONDS = 3600


class _WarnOnlyFilter(logging.Filter):
    def filter(self, record: logging.LogRecord) -> bool:
        return record.levelno >= logging.WARNING


def cleanup_logs(
    directory: str | None = None,
    *,
    now: float | None = None,
    retention_days: int = LOG_RETENTION_DAYS,
    max_bytes: int = LOG_MAX_BYTES,
    dry_run: bool = False,
) -> dict[str, Any]:
    """清理 Worker 本项目归档：14 天最大年龄、90% 容量预算，拒绝符号链接与外来文件。"""
    import os
    import time

    target = directory or os.environ.get("COMMERCE_LOG_DIRECTORY", DEFAULT_LOG_DIRECTORY)
    result = {"healthy": False, "deletedCount": 0, "deletedBytes": 0, "retainedBytes": 0, "rejectedForeign": 0}
    try:
        root = Path(target)
        if root.is_symlink():
            result["errorCode"] = "INVALID_LOG_DIRECTORY"
            return result
        real = root.resolve(strict=True)
        if not real.is_dir() or real.is_symlink():
            result["errorCode"] = "INVALID_LOG_DIRECTORY"
            return result
    except (OSError, ValueError):
        result["errorCode"] = "LOG_DIRECTORY_UNAVAILABLE"
        return result

    current = now if now is not None else time.time()
    cutoff = current - retention_days * 86400
    budget = max_bytes * 9 // 10
    archives: list[tuple[float, int, Any]] = []
    rejected = 0
    try:
        for folder in (real, real / "archive"):
            if not folder.is_dir() or folder.is_symlink():
                continue
            for entry in folder.iterdir():
                name = entry.name.lower()
                if name == ACTIVE_WORKER_LOG:
                    continue
                if entry.is_symlink():
                    rejected += 1
                    continue
                if entry.is_dir():
                    continue
                if not entry.is_file():
                    rejected += 1
                    continue
                if WORKER_ARCHIVE_RE.match(name):
                    stat = entry.stat()
                    archives.append((stat.st_mtime, stat.st_size, entry))
                else:
                    rejected += 1
        active = real / ACTIVE_WORKER_LOG
        retained = active.stat().st_size if active.is_file() and not active.is_symlink() else 0
        deleted_count = 0
        deleted_bytes = 0
        remaining = []
        for modified, size, entry in archives:
            if modified < cutoff:
                if not dry_run:
                    entry.unlink(missing_ok=True)
                deleted_count += 1
                deleted_bytes += size
            else:
                retained += size
                remaining.append((modified, size, entry))
        if retained > budget:
            for modified, size, entry in sorted(remaining, key=lambda item: item[0]):
                if retained <= budget:
                    break
                if not dry_run:
                    entry.unlink(missing_ok=True)
                retained -= size
                deleted_count += 1
                deleted_bytes += size
        result.update({
            "healthy": True,
            "deletedCount": deleted_count,
            "deletedBytes": deleted_bytes,
            "retainedBytes": retained,
            "rejectedForeign": rejected,
        })
    except OSError:
        result["errorCode"] = "LOG_CLEANUP_FAILED"
    return result


def debug_lease_active(until: str | None = None) -> bool:
    """24 小时 DEBUG 租约到期即关闭，重启不续期。"""
    import os
    from datetime import datetime, timezone

    value = until if until is not None else os.environ.get("COMMERCE_LOG_DEBUG_LEASE_UNTIL", "")
    if not value or len(value) > 64:
        return False
    try:
        expiry = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if expiry.tzinfo is None:
            return False
        return datetime.now(timezone.utc) < expiry
    except ValueError:
        return False


class WorkerSpanRecorder:
    """Worker 进程内受控 span 记录器，与 Java ObservationRecorder 字段和安全过滤对齐。"""

    def __init__(self) -> None:
        self._spans: list[dict[str, Any]] = []
        self._listeners: list[Any] = []
        self._current_span: ContextVar[str | None] = ContextVar(
            "commerce_observability_current_span", default=None
        )

    def add_listener(self, listener: Any) -> None:
        self._listeners.append(listener)

    def spans(self) -> list[dict[str, Any]]:
        return list(self._spans)

    def clear(self) -> None:
        self._spans.clear()

    def start(self, name: str, kind: str, attributes: Mapping[str, Any] | None = None):
        return _WorkerSpanHandle(self, name, kind, attributes or {})

    def _append(self, span: dict[str, Any]) -> None:
        self._spans.append(span)
        if len(self._spans) > 2048:
            del self._spans[0]
        for listener in self._listeners:
            try:
                listener.publish(span)
            except Exception:
                pass


class _WorkerSpanHandle:
    def __init__(self, recorder: WorkerSpanRecorder, name: str, kind: str,
                 attributes: Mapping[str, Any]) -> None:
        self._recorder = recorder
        self._name = name
        self._kind = kind
        self._correlation = current_correlation()
        self._parent_span_id = self._correlation.parent_span_id if self._correlation else None
        self._span_id = new_span_id()
        self._token = recorder._current_span.set(self._span_id)
        self._timestamp = __import__("datetime").datetime.now(__import__("datetime").timezone.utc).isoformat()
        self._started = __import__("time").perf_counter()
        self._attributes = filter_export_attributes(attributes)
        self._outcome = "UNKNOWN"
        self._error_code: str | None = None
        self._status = "OK"
        self._closed = False

    def set_attribute(self, key: str, value: Any) -> None:
        self._attributes.update(filter_export_attributes({key: value}))

    def set_outcome(self, value: str) -> None:
        if valid_id(value):
            self._outcome = value

    def mark_error(self, code: str) -> None:
        if valid_id(code):
            self._status = "ERROR"
            self._outcome = "FAILED"
            self._error_code = code

    def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        try:
            self._recorder._current_span.reset(self._token)
        finally:
            duration_ms = int((__import__("time").perf_counter() - self._started) * 1000)
            safe = dict(self._attributes)
            safe["commerce.event"] = self._name
            safe["commerce.outcome"] = self._outcome
            if self._error_code:
                safe["commerce.error.code"] = self._error_code
            self._recorder._append({
                "name": self._name,
                "kind": self._kind,
                "traceId": self._correlation.trace_id if self._correlation else None,
                "parentSpanId": self._parent_span_id,
                "spanId": self._span_id,
                "timestamp": self._timestamp,
                "durationMs": duration_ms,
                "outcome": self._outcome,
                "errorCode": self._error_code,
                "status": self._status,
                "attributes": safe,
            })


worker_spans = WorkerSpanRecorder()


class OtlpMetadataExporter:
    """默认关闭的有界 OTLP/HTTP 元数据导出器；故障或队列满不阻断评分。"""

    ALLOWED_PREFIXES = ("ragas.", "branch.", "graph.", "model.", "retrieval.", "tool.", "sql.")

    def __init__(
        self,
        enabled: bool = False,
        endpoint: str = "",
        public_key: str = "",
        secret_key: str = "",
        allow_insecure_http: bool = False,
        timeout_seconds: int = 2,
        queue_capacity: int = 512,
        batch_size: int = 128,
        schedule_delay_seconds: int = 3,
        shutdown_flush_seconds: int = 3,
    ) -> None:
        import base64
        import queue
        import threading
        from urllib.parse import urlparse

        self.state = "DISABLED"
        self.queue = None
        self.sent = 0
        self.dropped = 0
        self.last_error_code: str | None = None
        self._stop = threading.Event()
        self._thread = None
        self._last_drop_at = 0.0
        self._timeout_seconds = max(1, min(5, timeout_seconds))
        self._batch_size = max(1, min(128, batch_size))
        self._delay = max(1, min(10, schedule_delay_seconds))
        self._flush_wait = max(1, min(5, shutdown_flush_seconds))

        if not enabled:
            return
        parsed = urlparse(endpoint.strip())
        loopback = parsed.hostname in ("127.0.0.1", "localhost", "::1")
        if parsed.scheme == "https" or (parsed.scheme == "http" and allow_insecure_http and loopback):
            if parsed.hostname and not parsed.username and not parsed.query and not parsed.fragment:
                if public_key and secret_key and all(0x20 <= ord(c) <= 0x7e for c in public_key + secret_key):
                    self.state = "ENABLED"
                    self._endpoint = endpoint.strip()
                    self._authorization = "Basic " + base64.b64encode(
                        (public_key + ":" + secret_key).encode("utf-8")
                    ).decode("ascii")
                    self.queue = queue.Queue(maxsize=max(1, min(512, queue_capacity)))
                    self._thread = threading.Thread(target=self._loop, daemon=True)
                    self._thread.start()
                    return
        self.state = "CONFIG_INVALID"

    @classmethod
    def from_env(cls) -> OtlpMetadataExporter:
        import os

        return cls(
            enabled=os.environ.get("COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_ENABLED", "").lower() == "true",
            endpoint=os.environ.get("COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_ENDPOINT", ""),
            public_key=os.environ.get("COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_PUBLIC_KEY", ""),
            secret_key=os.environ.get("COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_SECRET_KEY", ""),
            allow_insecure_http=os.environ.get(
                "COMMERCE_OBSERVABILITY_WORKER_ALLOW_INSECURE_HTTP", ""
            ).lower() == "true",
        )

    def publish(self, span: dict[str, Any]) -> None:
        if self.queue is None or not any(str(span.get("name", "")).startswith(p) for p in self.ALLOWED_PREFIXES):
            return
        try:
            self.queue.put_nowait(span)
        except Exception:
            self._record_drop("QUEUE_FULL")

    def self_check(self) -> dict[str, Any]:
        return {
            "state": self.state,
            "sent": self.sent,
            "dropped": self.dropped,
            "lastErrorCode": self.last_error_code,
            "queueSize": self.queue.qsize() if self.queue is not None else 0,
        }

    def flush_now(self) -> None:
        if self.queue is None:
            return
        batch: list[dict[str, Any]] = []
        while len(batch) < self._batch_size:
            try:
                batch.append(self.queue.get_nowait())
            except Exception:
                break
        if not batch:
            return
        import json
        import urllib.error
        import urllib.request

        from datetime import datetime

        spans = []
        for span in batch:
            attributes = filter_export_attributes(span.get("attributes") or {})
            entry = {
                "traceId": span.get("traceId"),
                "spanId": span.get("spanId"),
                "name": span.get("name"),
                "attributes": [{"key": k, "value": {"stringValue": str(v)}} for k, v in attributes.items()],
            }
            if isinstance(span.get("timestamp"), str):
                try:
                    started = datetime.fromisoformat(span["timestamp"].replace("Z", "+00:00"))
                    start_ns = int(started.timestamp()) * 1_000_000_000 + started.microsecond * 1000
                    entry["startTimeUnixNano"] = str(start_ns)
                    entry["endTimeUnixNano"] = str(start_ns + max(0, int(span.get("durationMs") or 0)) * 1_000_000)
                except ValueError:
                    pass
            if span.get("parentSpanId"):
                entry["parentSpanId"] = span["parentSpanId"]
            spans.append(entry)
        payload = json.dumps({"resourceSpans": [{
            "resource": {"attributes": [{"key": "service.name", "value": {"stringValue": "commerce-evaluation-worker"}}]},
            "scopeSpans": [{"scope": {"name": "commerce.observability", "version": "1.0"}, "spans": spans}]
        }]}).encode("utf-8")
        request = urllib.request.Request(
            self._endpoint,
            data=payload,
            headers={"Content-Type": "application/json", "Authorization": self._authorization,
                     "x-langfuse-ingestion-version": "4"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=self._timeout_seconds) as response:
                if 200 <= response.status < 300:
                    self.sent += len(batch)
                    return
            self._record_drop("EXPORT_REJECTED")
        except urllib.error.HTTPError as failure:
            self._record_drop("AUTH_REJECTED" if failure.code in (401, 403) else "EXPORT_REJECTED")
        except Exception:
            self._record_drop("EXPORT_UNAVAILABLE")

    def close(self) -> None:
        if self.queue is None:
            return
        self.flush_now()
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=self._flush_wait)

    def _loop(self) -> None:
        import time

        while not self._stop.wait(self._delay):
            try:
                self.flush_now()
            except Exception:
                self._record_drop("EXPORT_UNAVAILABLE")

    def _record_drop(self, code: str) -> None:
        import time

        self.last_error_code = code if valid_id(code) else "EXPORT_UNAVAILABLE"
        self.dropped += 1
        now = time.monotonic()
        if now - self._last_drop_at >= 60:
            self._last_drop_at = now
            logging.warning("observability.export_dropped", extra={
                "commerce_outcome": "DEGRADED", "commerce_error_code": self.last_error_code,
            })


_logging_installed = False
_cleanup_timer: threading.Timer | None = None


def install_logging(directory: str | None = None) -> None:
    """配置 Worker 持久单行 JSON 日志 + 有限控制台故障摘要；文件故障不阻断评分。"""
    global _logging_installed, _cleanup_timer
    if _logging_installed:
        return
    _logging_installed = True
    import os
    from logging.handlers import RotatingFileHandler

    log_dir = directory or os.environ.get("COMMERCE_LOG_DIRECTORY", DEFAULT_LOG_DIRECTORY)
    formatter = SafeJsonFormatter()
    root = logging.getLogger()
    root.handlers.clear()
    try:
        os.makedirs(log_dir, exist_ok=True)
        file_handler = RotatingFileHandler(
            os.path.join(log_dir, ACTIVE_WORKER_LOG),
            maxBytes=ACTIVE_FILE_MAX_BYTES,
            backupCount=5,
            encoding="utf-8",
        )
        file_handler.setFormatter(formatter)
        root.addHandler(file_handler)
    except OSError:
        print("observability.log_degraded outcome=REJECTED", file=sys.stderr)
    console = logging.StreamHandler()
    console.addFilter(_WarnOnlyFilter())
    console.setFormatter(formatter)
    root.addHandler(console)
    root.setLevel(logging.DEBUG if debug_lease_active() else logging.INFO)

    def periodic() -> None:
        global _cleanup_timer
        cleanup_logs(log_dir)
        root.setLevel(logging.DEBUG if debug_lease_active() else logging.INFO)
        _cleanup_timer = threading.Timer(CLEANUP_INTERVAL_SECONDS, periodic)
        _cleanup_timer.daemon = True
        _cleanup_timer.start()

    from commerce_evaluation.observability import OtlpMetadataExporter

    exporter = OtlpMetadataExporter.from_env()
    worker_spans.add_listener(exporter)
    cleanup_logs(log_dir)
    _cleanup_timer = threading.Timer(CLEANUP_INTERVAL_SECONDS, periodic)
    _cleanup_timer.daemon = True
    _cleanup_timer.start()
