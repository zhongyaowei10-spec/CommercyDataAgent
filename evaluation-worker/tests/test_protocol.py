import copy
import json
from pathlib import Path

import pytest
from pydantic import ValidationError
from commerce_evaluation.protocol import ScoreRequest, ScoreResponse, decode_request, decode_response

DATA = json.loads((Path(__file__).parents[1] / "protocol/v1-examples.json").read_text("utf-8"))


def test_shared_examples_round_trip():
    assert json.loads(ScoreRequest.model_validate(DATA["request"]).model_dump_json()) == DATA["request"]
    for name in ("success", "na", "error"):
        assert json.loads(ScoreResponse.model_validate(DATA[name]).model_dump_json()) == DATA[name]


@pytest.mark.parametrize("field,value", [
    ("protocolVersion", 2), ("protocolVersion", "1"), ("apiKey", "secret"),
    ("question", ""), ("retrievedContexts", []), ("judgeConfigId", "../secret"),
])
def test_invalid_request(field, value):
    payload = copy.deepcopy(DATA["request"])
    payload[field] = value
    with pytest.raises(ValueError):
        decode_request(json.dumps(payload))


@pytest.mark.parametrize("field,value", [
    ("score", -0.1), ("score", 1.1), ("score", "0.75"), ("score", True),
    ("score", float("nan")), ("protocolVersion", 2), ("status", "OK"),
    ("apiKey", "secret"), ("reason", "stack trace with secret"),
    ("judgeConfigHash", "secret"), ("claims", [{"statement": "x", "supported": True, "password": "secret"}]),
])
def test_invalid_response(field, value):
    payload = copy.deepcopy(DATA["success"])
    payload[field] = value
    with pytest.raises(ValueError):
        decode_response(json.dumps(payload))


def test_non_success_cannot_have_score_and_success_requires_score():
    for name in ("na", "error"):
        payload = copy.deepcopy(DATA[name])
        payload["score"] = 0
        with pytest.raises(ValidationError):
            ScoreResponse.model_validate(payload)
    payload = copy.deepcopy(DATA["success"])
    payload["score"] = None
    with pytest.raises(ValidationError):
        ScoreResponse.model_validate(payload)


def test_bounded_payload_duplicate_keys_and_strict_nested_types():
    with pytest.raises(ValueError):
        decode_request(" " * 262145)
    with pytest.raises(ValueError):
        decode_request('{"protocolVersion": 1, "protocolVersion": 2}')
    payload = copy.deepcopy(DATA["success"])
    payload["claims"][0]["supported"] = "true"
    with pytest.raises(ValueError):
        decode_response(json.dumps(payload))


def test_missing_nullable_field_and_fractional_version_are_invalid():
    payload = copy.deepcopy(DATA["na"])
    del payload["score"]
    with pytest.raises(ValueError):
        decode_response(json.dumps(payload))
    payload = copy.deepcopy(DATA["request"])
    payload["protocolVersion"] = 1.5
    with pytest.raises(ValueError):
        decode_request(json.dumps(payload))


def test_health_uses_installed_framework_versions():
    from fastapi.testclient import TestClient
    from commerce_evaluation.app import app
    client = TestClient(app)
    health = client.get("/health").json()
    assert health["status"] == "UP"
    assert health["protocolVersion"] == 1
    assert health["ragasVersion"] == "0.4.4"
    assert len(health["judgeConfigHash"]) == 64
    assert health["judgeConfigId"]


def test_validation_error_does_not_echo_credential_value():
    payload = copy.deepcopy(DATA["request"])
    payload["apiKey"] = "secret-api-key-123"
    with pytest.raises(ValueError) as error:
        decode_request(json.dumps(payload))
    assert "secret-api-key-123" not in str(error.value)
