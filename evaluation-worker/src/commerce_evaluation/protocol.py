"""Java 与 Worker 共用的严格 v1 评分协议。"""

import json
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator

MAX_BYTES = 262144
Identifier = Annotated[str, StringConstraints(min_length=1, max_length=100, pattern=r"^[a-zA-Z0-9][a-zA-Z0-9_.-]*$")]
Text = Annotated[str, StringConstraints(min_length=1, max_length=16000)]
Reason = Literal["SCORED", "NO_CLAIMS", "NO_RESPONSE", "UNSUPPORTED_PROTOCOL", "JUDGE_TIMEOUT", "JUDGE_UNAVAILABLE", "INVALID_OUTPUT"]


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, hide_input_in_errors=True)


class ScoreIdentity(StrictModel):
    protocolVersion: Literal[1]
    runId: Identifier
    sampleId: Identifier
    attemptId: Identifier
    metricId: Literal["faithfulness"]
    metricVersion: Literal["1"]

    @model_validator(mode="before")
    @classmethod
    def integer_version(cls, value):
        if isinstance(value, dict) and type(value.get("protocolVersion")) is not int:
            raise ValueError("protocolVersion must be integer 1")
        return value


class ScoreRequest(ScoreIdentity):
    question: Text
    response: Annotated[str, StringConstraints(max_length=16000)]
    retrievedContexts: Annotated[list[Text], Field(min_length=1, max_length=64)]
    judgeConfigId: Identifier


class Claim(StrictModel):
    statement: Text
    supported: bool


class ScoreResponse(ScoreIdentity):
    engineVersion: Identifier
    judgeConfigHash: Annotated[str, StringConstraints(pattern=r"^[a-f0-9]{64}$")]
    status: Literal["SUCCESS", "NOT_APPLICABLE", "ERROR"]
    score: Annotated[float | None, Field(ge=0, le=1, allow_inf_nan=False)]
    reason: Reason
    claims: Annotated[list[Claim], Field(max_length=128)]

    @model_validator(mode="after")
    def consistent_status(self):
        if self.status == "SUCCESS":
            if self.score is None or self.reason != "SCORED" or not self.claims:
                raise ValueError("successful scoring requires score and claims")
            expected = sum(c.supported for c in self.claims) / len(self.claims)
            if abs(self.score - expected) > 1e-9:
                raise ValueError("score differs from supported claims")
        else:
            if self.score is not None or self.claims:
                raise ValueError("non-success must not contain score or claims")
            allowed = ("NO_CLAIMS", "NO_RESPONSE") if self.status == "NOT_APPLICABLE" else (
                "UNSUPPORTED_PROTOCOL", "JUDGE_TIMEOUT", "JUDGE_UNAVAILABLE", "INVALID_OUTPUT"
            )
            if self.reason not in allowed:
                raise ValueError("reason does not match status")
        return self


def _unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON key")
        result[key] = value
    return result


def _decode(payload: str, model):
    if len(payload.encode("utf-8")) > MAX_BYTES:
        raise ValueError("payload too large")
    value = json.loads(payload, object_pairs_hook=_unique)
    return model.model_validate(value)


def decode_request(payload: str) -> ScoreRequest:
    return _decode(payload, ScoreRequest)


def decode_response(payload: str) -> ScoreResponse:
    return _decode(payload, ScoreResponse)
