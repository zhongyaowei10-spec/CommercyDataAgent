"""Worker Faithfulness 评分、鉴权、N/A、错误分类与有限超时测试。"""
import asyncio
import copy
import json
from pathlib import Path
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

from commerce_evaluation.app import create_app
from commerce_evaluation.config import JudgeSettings, engine_version, judge_config_hash
from commerce_evaluation.protocol import ScoreResponse, decode_request, decode_response
from commerce_evaluation.scoring import (
    Claim,
    JudgeInvalidOutput,
    JudgeUnavailable,
    RagasFaithfulnessScorer,
    ScoringOutcome,
)

ROOT = Path(__file__).parents[1]
EXAMPLES = json.loads((ROOT / "protocol/v1-examples.json").read_text("utf-8"))
TOKEN = "worker-test-token"


def settings(timeout: float = 2.0, model: str = "judge-test", api_key: str = "test-key", token: str = TOKEN):
    return JudgeSettings(
        config_id="judge-local-v1",
        provider="openai",
        model=model,
        base_url="",
        api_key=api_key,
        timeout_seconds=timeout,
        worker_token=token,
    )


def request_body():
    return copy.deepcopy(EXAMPLES["request"])


class FakeScorer:
    def __init__(self, outcome):
        self.outcome = outcome
        self.calls = 0

    async def score(self, request):
        self.calls += 1
        if isinstance(self.outcome, BaseException):
            raise self.outcome
        if isinstance(self.outcome, float):
            await asyncio.sleep(self.outcome)
            return ScoringOutcome("SUCCESS", 0.0, "SCORED", [Claim("x", False)])
        return self.outcome


def call(client, body=None, token=TOKEN):
    headers = {"Content-Type": "application/json"}
    if token is not None:
        headers["Authorization"] = "Bearer " + token
    return client.post("/v1/success" if False else "/v1/score", content=json.dumps(body or request_body()), headers=headers)


def test_scored_three_of_four_returns_075_and_claims():
    outcome = ScoringOutcome(
        "SUCCESS",
        0.75,
        "SCORED",
        [Claim("声明一", True), Claim("声明二", True), Claim("声明三", True), Claim("声明四", False)],
    )
    fake = FakeScorer(outcome)
    app = create_app(settings=settings(), scorer=fake)
    response = call(TestClient(app))
    assert response.status_code == 200
    payload = json.loads(response.text)
    assert payload["status"] == "SUCCESS"
    assert payload["score"] == 0.75
    assert payload["reason"] == "SCORED"
    assert [claim["supported"] for claim in payload["claims"]] == [True, True, True, False]
    assert payload["engineVersion"] == engine_version()
    assert payload["judgeConfigHash"] == judge_config_hash(settings())
    assert payload["runId"] == "run-1"
    assert payload["attemptId"] == "attempt-1"
    ScoreResponse.model_validate(payload)
    assert fake.calls == 1


def test_no_scorable_content_is_not_applicable_without_fake_score():
    fake = FakeScorer(ScoringOutcome("NOT_APPLICABLE", None, "NO_CLAIMS", []))
    app = create_app(settings=settings(), scorer=fake)
    response = call(TestClient(app))
    assert response.status_code == 200
    payload = json.loads(response.text)
    assert payload["status"] == "NOT_APPLICABLE"
    assert payload["score"] is None
    assert payload["claims"] == []
    assert payload["reason"] == "NO_CLAIMS"

    body = request_body()
    body["response"] = ""
    real = RagasFaithfulnessScorer(settings(), metric_factory=lambda _: pytest.fail("should not call judge"))
    response = call(TestClient(create_app(settings=settings(), scorer=real)), body)
    assert json.loads(response.text)["reason"] == "NO_RESPONSE"
    assert json.loads(response.text)["score"] is None


class FakeMetric:
    def __init__(self, statements, verdicts):
        self.statements = statements
        self.verdicts = verdicts

    async def _create_statements(self, question, response):
        return self.statements

    async def _create_verdicts(self, statements, context):
        return SimpleNamespace(statements=self.verdicts)

    def _compute_score(self, verdicts):
        if not verdicts.statements:
            return float("nan")
        return sum(1 for v in verdicts.statements if v.verdict == 1) / len(verdicts.statements)


def test_ragas_pipeline_scorer_builds_claims_and_score():
    claims = [
        SimpleNamespace(statement="声明一", verdict=1),
        SimpleNamespace(statement="声明二", verdict=1),
        SimpleNamespace(statement="声明三", verdict=1),
        SimpleNamespace(statement="声明四", verdict=0),
    ]
    metric = FakeMetric(["一", "二", "三", "四"], claims)
    scorer = RagasFaithfulnessScorer(settings(), metric_factory=lambda _: metric)
    outcome = asyncio.run(scorer.score(decode_request(json.dumps(request_body()))))
    assert outcome.status == "SUCCESS"
    assert outcome.score == 0.75
    assert outcome.reason == "SCORED"
    assert [claim.supported for claim in outcome.claims] == [True, True, True, False]

    empty = RagasFaithfulnessScorer(settings(), metric_factory=lambda _: FakeMetric([], []))
    outcome = asyncio.run(empty.score(decode_request(json.dumps(request_body()))))
    assert outcome.status == "NOT_APPLICABLE"
    assert outcome.reason == "NO_CLAIMS"
    assert outcome.score is None

    invalid_verdict = RagasFaithfulnessScorer(
        settings(), metric_factory=lambda _: FakeMetric(["x"], [SimpleNamespace(statement="x", verdict=2)])
    )
    with pytest.raises(JudgeInvalidOutput):
        asyncio.run(invalid_verdict.score(decode_request(json.dumps(request_body()))))


def test_format_failure_is_error_without_score():
    fake = FakeScorer(JudgeInvalidOutput("bad format"))
    response = call(TestClient(create_app(settings=settings(), scorer=fake)))
    assert response.status_code == 200
    payload = json.loads(response.text)
    assert payload["status"] == "ERROR"
    assert payload["reason"] == "INVALID_OUTPUT"
    assert payload["score"] is None
    assert payload["claims"] == []


def test_provider_timeout_and_unavailable_are_errors():
    fake = FakeScorer(JudgeUnavailable("no provider"))
    response = call(TestClient(create_app(settings=settings(), scorer=fake)))
    payload = json.loads(response.text)
    assert payload["status"] == "ERROR"
    assert payload["reason"] == "JUDGE_UNAVAILABLE"
    assert payload["score"] is None

    slow = FakeScorer(1.0)
    app = create_app(settings=settings(timeout=0.05), scorer=slow)
    response = call(TestClient(app))
    payload = json.loads(response.text)
    assert payload["status"] == "ERROR"
    assert payload["reason"] == "JUDGE_TIMEOUT"
    assert payload["score"] is None
    assert payload["claims"] == []


def test_auth_required_and_errors_do_not_echo_secrets():
    fake = FakeScorer(ScoringOutcome("SUCCESS", 0.0, "SCORED", [Claim("x", False)]))
    client = TestClient(create_app(settings=settings(), scorer=fake))
    assert call(client, token=None).status_code == 401
    assert call(client, token="wrong-secret").status_code == 401
    assert fake.calls == 0
    missing = TestClient(create_app(settings=settings(token=""), scorer=fake))
    assert call(missing, token="anything").status_code == 503
    bad = client.post(
        "/v1/score",
        content=json.dumps({**request_body(), "apiKey": "secret-api-key-123"}),
        headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"},
    )
    assert bad.status_code == 400
    assert "secret-api-key-123" not in bad.text
    assert fake.calls == 0


def test_invalid_payload_oversize_and_health_config():
    app = create_app(settings=settings(), scorer=FakeScorer(ScoringOutcome("NOT_APPLICABLE", None, "NO_CLAIMS", [])))
    client = TestClient(app)
    response = client.post(
        "/v1/score",
        content="not-json",
        headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"},
    )
    assert response.status_code == 400
    oversized = client.post(
        "/v1/score",
        content=json.dumps({**request_body(), "response": "x" * 300000}),
        headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"},
    )
    assert oversized.status_code == 413
    health = client.get("/health").json()
    assert health["status"] == "UP"
    assert health["protocolVersion"] == 1
    assert health["ragasVersion"] == "0.4.4"
    assert health["judgeConfigId"] == "judge-local-v1"
    assert health["judgeConfigHash"] == judge_config_hash(settings())
    assert health["judgeConfigured"] is True
    assert "test-key" not in json.dumps(health)
