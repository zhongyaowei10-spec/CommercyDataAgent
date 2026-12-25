"""Worker 可选 OTLP 元数据导出的默认关闭、白名单与故障隔离测试。"""

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from commerce_evaluation.observability import OtlpMetadataExporter, current_correlation, correlation_scope

SECRET = "SECRET_PROBE_71cd"


class _Receiver(BaseHTTPRequestHandler):
    status = 200
    delay = 0.0
    bodies = []

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        _Receiver.bodies.append(self.rfile.read(length).decode("utf-8"))
        if self.delay:
            time.sleep(self.delay)
        self.send_response(_Receiver.status)
        self.end_headers()

    def log_message(self, format, *args):
        return


def _server(status=200, delay=0.0):
    _Receiver.status = status
    _Receiver.delay = delay
    _Receiver.bodies = []
    server = ThreadingHTTPServer(("127.0.0.1", 0), _Receiver)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server


def _config(server, **overrides):
    config = {
        "enabled": True,
        "endpoint": f"http://127.0.0.1:{server.server_address[1]}/api/public/otel/v1/traces",
        "public_key": "pk-lf-test",
        "secret_key": "sk-lf-test",
        "allow_insecure_http": True,
        "timeout_seconds": 1,
    }
    config.update(overrides)
    return config


def test_disabled_exporter_never_sends():
    exporter = OtlpMetadataExporter()
    assert exporter.self_check()["state"] == "DISABLED"
    assert exporter.self_check()["sent"] == 0
    assert exporter.self_check()["dropped"] == 0


def test_enabled_exporter_sends_metadata_only():
    server = _server()
    try:
        exporter = OtlpMetadataExporter(**_config(server))
        try:
            exporter.publish({
                "name": "ragas.score",
                "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
                "spanId": "00f067aa0ba902b7",
                "attributes": {"commerce.score.status": "ERROR", "question": SECRET},
            })
            exporter.flush_now()
            assert len(_Receiver.bodies) == 1
            assert "ragas.score" in _Receiver.bodies[0]
            resource = json.loads(_Receiver.bodies[0])["resourceSpans"][0]["resource"]
            assert resource["attributes"][0]["value"]["stringValue"] == "commerce-evaluation-worker"
            assert SECRET not in _Receiver.bodies[0]
            assert "sk-lf-test" not in _Receiver.bodies[0]
            assert exporter.self_check()["sent"] == 1
        finally:
            exporter.close()
    finally:
        server.shutdown()


def test_auth_failure_and_timeout_are_isolated():
    server = _server(status=401)
    try:
        exporter = OtlpMetadataExporter(**_config(server, queue_capacity=1))
        try:
            for _ in range(3):
                exporter.publish({"name": "ragas.score", "attributes": {"commerce.outcome": "SUCCESS"}})
            exporter.flush_now()
            assert exporter.self_check()["dropped"] > 0
            assert exporter.self_check()["lastErrorCode"] in ("AUTH_REJECTED", "QUEUE_FULL")
        finally:
            exporter.close()
    finally:
        server.shutdown()

    slow = _server(status=200, delay=2.5)
    try:
        exporter = OtlpMetadataExporter(**_config(slow))
        try:
            exporter.publish({"name": "ragas.score", "attributes": {"commerce.outcome": "SUCCESS"}})
            started = time.monotonic()
            exporter.flush_now()
            assert time.monotonic() - started < 2.0
            assert exporter.self_check()["lastErrorCode"] == "EXPORT_UNAVAILABLE"
        finally:
            exporter.close()
    finally:
        slow.shutdown()
