"""Worker 关联载体、单行安全日志与出口过滤的核心测试。"""

import asyncio
import json
import logging

import pytest

from commerce_evaluation.observability import (
    RedactionError,
    correlation_scope,
    current_correlation,
    extract_traceparent,
    filter_export_attributes,
    inject_traceparent,
    safe_exception_summary,
    safe_log_event,
    SafeJsonFormatter,
)

TRACE = "4bf92f3577b34da6a3ce929d0e0e4736"
SPAN = "00f067aa0ba902b7"
SECRET = "SECRET_PROBE_71cd"


def test_correlation_scope_isolates_concurrent_tasks():
    async def run():
        inside = asyncio.Event()
        release = asyncio.Event()

        async def worker(label: str):
            async with correlation_scope(business_ids={"evaluationRunId": "eval-" + label}) as correlation:
                assert correlation.evaluation_run_id == "eval-" + label
                assert current_correlation().trace_id == correlation.trace_id
                inside.set()
                await release.wait()
                assert current_correlation().request_id == correlation.request_id
                return correlation.trace_id, correlation.request_id

        async with correlation_scope(business_ids={"evaluationRunId": "eval-parent"}) as parent:
            first = asyncio.create_task(worker("a"))
            second = asyncio.create_task(worker("b"))
            await asyncio.gather(inside.wait(), asyncio.sleep(0))
            assert current_correlation().request_id == parent.request_id
            release.set()
            traces = await asyncio.gather(first, second)
            assert traces[0][0] != traces[1][0]
            assert traces[0][1] != traces[1][1]
            assert current_correlation().request_id == parent.request_id
        assert current_correlation() is None

    asyncio.run(run())


def test_correlation_scope_cleans_on_exception():
    async def run():
        with pytest.raises(RuntimeError):
            async with correlation_scope():
                assert current_correlation() is not None
                raise RuntimeError("scoring failed " + SECRET)
        assert current_correlation() is None

    asyncio.run(run())


def test_traceparent_compatibility_with_java_vector():
    header = f"00-{TRACE}-{SPAN}-01"
    parsed = extract_traceparent({"traceparent": header})
    assert parsed is not None
    assert parsed.trace_id == TRACE
    assert parsed.parent_span_id == SPAN
    assert parsed.as_header() == header

    assert extract_traceparent({}) is None
    assert extract_traceparent({"traceparent": header + "\nX-Evil: 1"}) is None
    assert extract_traceparent({"traceparent": "00-" + "0" * 32 + "-" + SPAN + "-01"}) is None
    assert extract_traceparent({"traceparent": header.upper()}) is None


def test_inject_traceparent_uses_current_span():
    async def run():
        async with correlation_scope():
            headers = {}
            inject_traceparent(headers)
            parsed = extract_traceparent(headers)
            assert parsed is not None
            assert current_correlation().traceparent() == headers["traceparent"]

    asyncio.run(run())


def test_whitelist_projection_rejects_secrets_and_injection():
    event = safe_log_event(
        timestamp="2026-12-24T16:00:00Z",
        service="commerce-evaluation-worker",
        environment="evaluation",
        level="INFO",
        event="score.completed",
        outcome="SUCCESS",
        durationMs=12,
        traceId=TRACE,
        spanId=SPAN,
    )
    assert "\n" not in event
    assert json.loads(event)["event"] == "score.completed"

    for key, value in {
        "question": SECRET,
        "response": SECRET,
        "retrievedContexts": [SECRET],
        "claims": [{"statement": SECRET}],
        "authorization": "Bearer " + SECRET,
        "errorMessage": SECRET,
        "sql": "SELECT " + SECRET,
    }.items():
        with pytest.raises(RedactionError) as failure:
            safe_log_event(event="score.completed", **{key: value})
        assert str(failure.value) == "FIELD_NOT_ALLOWED"

    with pytest.raises(RedactionError):
        safe_log_event(event="line\ninject")
    with pytest.raises(RedactionError):
        safe_log_event(event="x" * 17000)


def test_exception_summary_keeps_frames_without_message_or_cause():
    def application_frame():
        raise ValueError("outer " + SECRET) from RuntimeError("cause " + SECRET)

    try:
        application_frame()
    except ValueError as error:
        summary = safe_exception_summary(error, application_marker="test_observability")
        encoded = json.dumps(summary)
        assert SECRET not in encoded
        assert "outer " not in encoded
        assert "cause " not in encoded
        assert summary["errorType"] == "ValueError"
        assert any(frame["method"] == "application_frame" for frame in summary["stackFrames"])


def test_export_filter_removes_automatic_framework_events():
    attributes = {
        "commerce.event": "ragas.score",
        "commerce.sample.id": "sample-1",
        "http.url": "https://judge.internal/v1?key=" + SECRET,
        "http.request.header.authorization": "Bearer " + SECRET,
        "db.statement": "SELECT " + SECRET,
        "gen_ai.prompt.0.content": SECRET,
        "gen_ai.completion.0.content": SECRET,
        "gen_ai.usage.input_tokens": 120,
        "custom.secret": SECRET,
    }
    filtered = filter_export_attributes(attributes)
    assert filtered == {
        "commerce.event": "ragas.score",
        "commerce.sample.id": "sample-1",
        "gen_ai.usage.input_tokens": 120,
    }
    assert SECRET not in json.dumps(filtered)


def test_formatter_suppresses_arbitrary_third_party_log_text():
    formatter = SafeJsonFormatter()
    record = logging.LogRecord(
        name="httpx", level=logging.WARNING, pathname="httpx.py", lineno=10,
        msg="request failed for %s", args=(SECRET,), exc_info=None,
    )
    line = formatter.format(record)
    assert "\n" not in line
    assert SECRET not in line
    assert json.loads(line)["event"] == "worker.log"
