"""评测 Worker HTTP 入口：严格协议、服务鉴权、有限超时与受控错误。"""

import asyncio
import hmac
from importlib.metadata import version

from fastapi import FastAPI, Header, Request
from fastapi.responses import JSONResponse, Response

from commerce_evaluation.config import (
    JudgeSettings,
    engine_version,
    judge_config_hash,
    load_settings,
)
from commerce_evaluation.protocol import MAX_BYTES, ScoreRequest, ScoreResponse, decode_request
from commerce_evaluation.scoring import (
    JudgeInvalidOutput,
    JudgeUnavailable,
    RagasFaithfulnessScorer,
    ScoringOutcome,
    classify_error,
)

MAX_BODY_BYTES = MAX_BYTES


def _response_payload(
    request: ScoreRequest,
    settings: JudgeSettings,
    outcome: ScoringOutcome,
) -> dict:
    return {
        "protocolVersion": request.protocolVersion,
        "runId": request.runId,
        "sampleId": request.sampleId,
        "attemptId": request.attemptId,
        "metricId": request.metricId,
        "metricVersion": request.metricVersion,
        "engineVersion": engine_version(),
        "judgeConfigHash": judge_config_hash(settings),
        "status": outcome.status,
        "score": outcome.score,
        "reason": outcome.reason,
        "claims": [
            {"statement": claim.statement, "supported": claim.supported}
            for claim in outcome.claims
        ],
    }


def _error_outcome(reason: str) -> ScoringOutcome:
    return ScoringOutcome("ERROR", None, reason, [])


def create_app(
    settings: JudgeSettings | None = None,
    scorer: object | None = None,
) -> FastAPI:
    configured = settings if settings is not None else load_settings()
    application = FastAPI(title="Commerce Evaluation Worker", version="0.1.0")
    application.state.settings = configured
    application.state.scorer = scorer if scorer is not None else RagasFaithfulnessScorer(configured)

    @application.get("/health")
    def health():
        return {
            "status": "UP",
            "protocolVersion": 1,
            "ragasVersion": version("ragas"),
            "judgeConfigId": configured.config_id,
            "judgeConfigHash": judge_config_hash(configured),
            "judgeConfigured": configured.configured,
        }

    @application.post("/v1/score")
    async def score(request: Request, authorization: str | None = Header(default=None)):
        if not configured.worker_token:
            return JSONResponse(status_code=503, content={"error": "worker credential is not configured"})
        expected = "Bearer " + configured.worker_token
        if authorization is None or not hmac.compare_digest(authorization, expected):
            return JSONResponse(status_code=401, content={"error": "unauthorized"})
        length_header = request.headers.get("content-length")
        if length_header is not None:
            try:
                if int(length_header) > MAX_BODY_BYTES:
                    return JSONResponse(status_code=413, content={"error": "payload too large"})
            except ValueError:
                return JSONResponse(status_code=400, content={"error": "invalid request"})
        body = await request.body()
        if len(body) > MAX_BODY_BYTES:
            return JSONResponse(status_code=413, content={"error": "payload too large"})
        try:
            payload = body.decode("utf-8")
            score_request = decode_request(payload)
        except Exception:
            # 严格协议解析失败不泄露输入片段、身份或凭据。
            return JSONResponse(status_code=400, content={"error": "invalid request"})
        outcome = await _run_scorer(application, score_request, configured)
        response = _response_payload(score_request, configured, outcome)
        validated = ScoreResponse.model_validate(response)
        return Response(content=validated.model_dump_json(), media_type="application/json")

    return application


async def _run_scorer(application: FastAPI, request: ScoreRequest, settings: JudgeSettings) -> ScoringOutcome:
    try:
        outcome = await asyncio.wait_for(
            application.state.scorer.score(request),
            timeout=settings.timeout_seconds,
        )
        if outcome.status not in ("SUCCESS", "NOT_APPLICABLE", "ERROR"):
            return _error_outcome("INVALID_OUTPUT")
        return outcome
    except (TimeoutError, asyncio.TimeoutError):
        return _error_outcome("JUDGE_TIMEOUT")
    except JudgeInvalidOutput:
        return _error_outcome("INVALID_OUTPUT")
    except JudgeUnavailable:
        return _error_outcome("JUDGE_UNAVAILABLE")
    except Exception as error:
        return _error_outcome(classify_error(error))


app = create_app()
