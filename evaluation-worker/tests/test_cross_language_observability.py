"""Java CLIENT 到 Worker SERVER 的跨语言 W3C 父子上下文与评分契约测试。"""

import asyncio

import httpx

from commerce_evaluation.app import create_app
from commerce_evaluation.config import JudgeSettings
from commerce_evaluation.observability import worker_spans
from commerce_evaluation.protocol import ScoreRequest
from commerce_evaluation.scoring import ScoringOutcome

TRACE = "4bf92f3577b34da6a3ce929d0e0e4736"
CLIENT_SPAN = "00f067aa0ba902b7"
SECRET = "SECRET_PROBE_71cd"


def _request():
    return ScoreRequest(
        protocolVersion=1,
        runId="run-1",
        sampleId="sample-1",
        attemptId="attempt-1",
        metricId="faithfulness",
        metricVersion="1",
        question="退款按哪天统计？",
        response="按退款成功日统计。",
        retrievedContexts=["退款金额以退款成功事件发生时间归属。"],
        judgeConfigId="judge-local-v1",
    )


class _FixedScorer:
    def __init__(self, outcome: ScoringOutcome):
        self._outcome = outcome

    async def score(self, request):
        return self._outcome


def _call(traceparent: str | None, status: str = "ERROR"):
    async def run():
        settings = JudgeSettings(worker_token="worker-secret-token")
        outcome = ScoringOutcome(status, None, "JUDGE_UNAVAILABLE", []) if status == "ERROR" else None
        app = create_app(settings, scorer=_FixedScorer(outcome) if outcome else None)
        headers = {"Authorization": "Bearer worker-secret-token"}
        if traceparent is not None:
            headers["traceparent"] = traceparent
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(transport=transport, base_url="http://worker") as client:
            return await client.post("/v1/score", content=_request().model_dump_json(), headers=headers)

    return asyncio.run(run())


def test_java_traceparent_becomes_server_parent_and_http200_error_stays_error():
    worker_spans.clear()
    response = _call(f"00-{TRACE}-{CLIENT_SPAN}-01", "ERROR")
    assert response.status_code == 200
    assert response.json()["status"] == "ERROR"
    spans = worker_spans.spans()
    assert len(spans) == 1
    span = spans[0]
    assert span["name"] == "ragas.score"
    assert span["kind"] == "SERVER"
    assert span["traceId"] == TRACE
    assert span["parentSpanId"] == CLIENT_SPAN
    assert span["attributes"]["commerce.score.status"] == "ERROR"
    assert span["attributes"]["commerce.evaluation_run.id"] == "run-1"
    assert span["attributes"]["commerce.sample.id"] == "sample-1"
    assert span["attributes"]["commerce.attempt.id"] == "attempt-1"
    assert SECRET not in str(span)


def test_invalid_or_missing_traceparent_still_scores_without_cross_trace_pollution():
    worker_spans.clear()
    for header in (None, f"00-{TRACE}-{CLIENT_SPAN}-01\nX-Evil: {SECRET}"):
        response = _call(header, "ERROR")
        assert response.status_code == 200
    spans = worker_spans.spans()
    assert len(spans) == 2
    assert all(span["traceId"] != TRACE for span in spans)
    assert all(span["parentSpanId"] is None for span in spans)
