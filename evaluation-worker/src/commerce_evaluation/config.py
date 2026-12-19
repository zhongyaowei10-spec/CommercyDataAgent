"""冻结评判配置与确定性摘要，不读取或回传数据库凭据。"""

from dataclasses import dataclass, field
from functools import lru_cache
import hashlib
import json
import os
from importlib.metadata import version

PROMPT_VERSION = "faithfulness-zh-v1"
JUDGE_TEMPERATURE = 0.0
JUDGE_TOP_P = 1.0
JUDGE_MAX_TOKENS = 2048
DEFAULT_TIMEOUT_SECONDS = 20.0
MAX_TIMEOUT_SECONDS = 120.0
SENTINEL = "__COMMERCE_EVAL_PROMPT_DIGEST__"


def engine_version() -> str:
    return "ragas-" + version("ragas")


@dataclass(frozen=True)
class JudgeSettings:
    config_id: str = "judge-local-v1"
    provider: str = "openai"
    model: str = ""
    base_url: str = ""
    api_key: str = field(default="", repr=False)
    timeout_seconds: float = DEFAULT_TIMEOUT_SECONDS
    worker_token: str = field(default="", repr=False)

    @property
    def configured(self) -> bool:
        return bool(self.model.strip() and self.api_key.strip())


@lru_cache(maxsize=1)
def prompt_digest() -> str:
    """采集实际使用的 Ragas 提示模板内容摘要，提示变更会改变评判配置摘要。"""
    from ragas.metrics.collections.faithfulness.util import (
        NLIStatementInput,
        NLIStatementPrompt,
        StatementGeneratorInput,
        StatementGeneratorPrompt,
    )

    generator = StatementGeneratorPrompt().to_string(
        StatementGeneratorInput(question=SENTINEL, answer=SENTINEL)
    )
    nli = NLIStatementPrompt().to_string(
        NLIStatementInput(context=SENTINEL, statements=[SENTINEL])
    )
    return hashlib.sha256((generator + "\n" + nli).encode("utf-8")).hexdigest()


def judge_config_document(settings: JudgeSettings) -> dict:
    """冻结评判配置的规范字段；不包含 API Key、传输地址或超时等部署细节。"""
    return {
        "configId": settings.config_id,
        "engineVersion": engine_version(),
        "maxTokens": JUDGE_MAX_TOKENS,
        "model": settings.model.strip(),
        "promptDigest": prompt_digest(),
        "promptVersion": PROMPT_VERSION,
        "provider": settings.provider.strip().lower(),
        "temperature": JUDGE_TEMPERATURE,
        "topP": JUDGE_TOP_P,
    }


def judge_config_hash(settings: JudgeSettings) -> str:
    encoded = json.dumps(
        judge_config_document(settings),
        sort_keys=True,
        ensure_ascii=False,
        separators=(",", ":"),
    ).encode("utf-8")
    return hashlib.sha256(encoded).hexdigest()


def _timeout(value: str) -> float:
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        return DEFAULT_TIMEOUT_SECONDS
    if not (1.0 <= parsed <= MAX_TIMEOUT_SECONDS):
        return DEFAULT_TIMEOUT_SECONDS
    return parsed


def load_settings(environ: dict | None = None) -> JudgeSettings:
    env = os.environ if environ is None else environ
    config_id = env.get("COMMERCE_EVAL_JUDGE_CONFIG_ID", "judge-local-v1").strip()
    provider = env.get("COMMERCE_EVAL_JUDGE_PROVIDER", "openai").strip().lower() or "openai"
    model = env.get("COMMERCE_EVAL_JUDGE_MODEL", "").strip()
    if not config_id or len(config_id) > 100 or not all(
        ch.isalnum() or ch in "_.-" for ch in config_id
    ):
        config_id = "judge-local-v1"
    if not all(ch.isalnum() or ch in "_.-:/" for ch in model):
        model = ""
    return JudgeSettings(
        config_id=config_id,
        provider=provider,
        model=model,
        base_url=env.get("COMMERCE_EVAL_JUDGE_BASE_URL", "").strip(),
        api_key=env.get("COMMERCE_EVAL_JUDGE_API_KEY", "").strip(),
        timeout_seconds=_timeout(env.get("COMMERCE_EVAL_JUDGE_TIMEOUT_SECONDS", "")),
        worker_token=env.get("COMMERCE_EVAL_WORKER_TOKEN", "").strip(),
    )
