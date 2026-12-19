"""Faithfulness 口径解释评分：使用 Ragas 0.4.4 两步提示管线并返回声明支持依据。"""

from dataclasses import dataclass, field
import math
from typing import Awaitable, Callable

from commerce_evaluation.config import (
    JUDGE_MAX_TOKENS,
    JUDGE_TEMPERATURE,
    JUDGE_TOP_P,
    JudgeSettings,
)
from commerce_evaluation.protocol import ScoreRequest

MAX_CLAIMS = 128
MAX_CLAIM_LENGTH = 16000


@dataclass(frozen=True)
class Claim:
    statement: str
    supported: bool


@dataclass(frozen=True)
class ScoringOutcome:
    status: str
    score: float | None
    reason: str
    claims: list[Claim] = field(default_factory=list)


class JudgeUnavailable(Exception):
    """评判依赖未配置或不可用。"""


class JudgeInvalidOutput(Exception):
    """评判模型输出无法形成合法声明判断。"""


def _has_required_field(value, name: str) -> bool:
    return hasattr(value, name)


def classify_error(error: BaseException) -> str:
    chain: list[BaseException] = []
    current: BaseException | None = error
    while current is not None and current not in chain and len(chain) < 12:
        chain.append(current)
        current = current.__cause__ or current.__context__
    names = {type(item).__name__ for item in chain}
    messages = " ".join(str(item).lower() for item in chain)
    if (
        any("timeout" in name.lower() for name in names)
        or isinstance(error, TimeoutError)
        or "timed out" in messages
        or "timeout" in messages
    ):
        return "JUDGE_TIMEOUT"
    if any(
        name
        in {
            "AuthenticationError",
            "PermissionDeniedError",
            "APIConnectionError",
            "RateLimitError",
            "InternalServerError",
            "ServiceUnavailableError",
            "NotFoundError",
            "BadRequestError",
        }
        for name in names
    ):
        return "JUDGE_UNAVAILABLE"
    for item in chain:
        status = getattr(item, "status_code", None)
        if isinstance(status, int):
            if status in (408, 504):
                return "JUDGE_TIMEOUT"
            return "JUDGE_UNAVAILABLE"
    if any(
        name in {"ValidationError", "JSONDecodeError", "InstructorRetryException"}
        or ("json" in name.lower() and "decode" in name.lower())
        for name in names
    ):
        return "INVALID_OUTPUT"
    return "JUDGE_UNAVAILABLE"


class RagasFaithfulnessScorer:
    """单题评分入口；metric_factory 仅用于确定性测试替身，生产使用 Ragas Faithfulness。"""

    def __init__(
        self,
        settings: JudgeSettings,
        metric_factory: Callable[[JudgeSettings], object] | None = None,
    ):
        self.settings = settings
        self._metric_factory = metric_factory or self._build_metric

    def _build_metric(self, settings: JudgeSettings):
        if not settings.configured:
            raise JudgeUnavailable("judge model or key is not configured")
        try:
            from openai import AsyncOpenAI
            from ragas.llms.base import llm_factory
            from ragas.metrics.collections import Faithfulness
        except Exception as unavailable:  # pragma: no cover - 依赖安装异常
            raise JudgeUnavailable("judge dependency unavailable") from unavailable
        try:
            client = AsyncOpenAI(
                api_key=settings.api_key,
                base_url=settings.base_url or None,
                timeout=settings.timeout_seconds,
                max_retries=0,
            )
            llm = llm_factory(
                settings.model,
                provider=settings.provider,
                client=client,
                temperature=JUDGE_TEMPERATURE,
                top_p=JUDGE_TOP_P,
                max_tokens=JUDGE_MAX_TOKENS,
            )
            return Faithfulness(llm=llm)
        except JudgeUnavailable:
            raise
        except Exception as unavailable:
            raise JudgeUnavailable("judge initialization unavailable") from unavailable

    async def score(self, request: ScoreRequest) -> ScoringOutcome:
        if request.response is None or not request.response.strip():
            return ScoringOutcome("NOT_APPLICABLE", None, "NO_RESPONSE", [])
        if not self.settings.configured:
            raise JudgeUnavailable("judge model or key is not configured")
        metric = self._metric_factory(self.settings)
        statements = await metric._create_statements(request.question, request.response)
        cleaned = [
            item.strip()
            for item in (statements or [])
            if isinstance(item, str) and item.strip()
        ]
        if not cleaned:
            return ScoringOutcome("NOT_APPLICABLE", None, "NO_CLAIMS", [])
        verdicts = await metric._create_verdicts(cleaned, "\n".join(request.retrievedContexts))
        claims: list[Claim] = []
        for verdict in getattr(verdicts, "statements", []) or []:
            if not _has_required_field(verdict, "statement") or not _has_required_field(
                verdict, "verdict"
            ):
                raise JudgeInvalidOutput("judge output is malformed")
            statement = str(verdict.statement).strip()
            if not statement or len(statement) > MAX_CLAIM_LENGTH:
                raise JudgeInvalidOutput("judge claim statement is invalid")
            if verdict.verdict not in (0, 1):
                raise JudgeInvalidOutput("judge verdict is not binary")
            claims.append(Claim(statement=statement, supported=verdict.verdict == 1))
        if not claims:
            return ScoringOutcome("NOT_APPLICABLE", None, "NO_CLAIMS", [])
        if len(claims) > MAX_CLAIMS:
            raise JudgeInvalidOutput("too many claims")
        supported = sum(1 for claim in claims if claim.supported)
        expected = supported / len(claims)
        if hasattr(metric, "_compute_score"):
            try:
                computed = float(metric._compute_score(verdicts))
            except Exception as invalid:
                raise JudgeInvalidOutput("judge score could not be computed") from invalid
        else:
            computed = expected
        if not math.isfinite(computed) or abs(computed - expected) > 1e-9:
            raise JudgeInvalidOutput("judge score differs from claims")
        return ScoringOutcome("SUCCESS", computed, "SCORED", claims)


Scorer = Callable[[ScoreRequest], Awaitable[ScoringOutcome]]
