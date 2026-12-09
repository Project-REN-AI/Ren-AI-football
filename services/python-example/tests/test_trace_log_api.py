# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
import logging
import re
from typing import Any

import pytest
from fastapi.testclient import TestClient

from python_example.api.app import create_app

TRACE_ID = "0af7651916cd43dd8448eb211c80319c"
PARENT_SPAN_ID = "b7ad6b7169203331"
TRACEPARENT = f"00-{TRACE_ID}-{PARENT_SPAN_ID}-01"
RFC3339_UTC = re.compile(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z")


def log_lines(capsys: pytest.CaptureFixture[str]) -> list[dict[str, Any]]:
    return [json.loads(line) for line in capsys.readouterr().out.splitlines()]


def access_log_lines(capsys: pytest.CaptureFixture[str]) -> list[dict[str, Any]]:
    return [line for line in log_lines(capsys) if line["message"] == "request completed"]


def test_access_log_line_carries_the_trace_id_of_the_received_traceparent(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    client.get("/greetings?name=Ren%20Football", headers={"traceparent": TRACEPARENT})

    [line] = access_log_lines(capsys)
    assert line["trace_id"] == TRACE_ID
    assert re.fullmatch(r"[0-9a-f]{16}", line["span_id"])
    assert line["span_id"] != PARENT_SPAN_ID
    assert line["service"] == "python-example"
    assert line["level"] == "INFO"
    assert RFC3339_UTC.fullmatch(line["timestamp"])
    assert line["http.request.method"] == "GET"
    assert line["url.path"] == "/greetings"
    assert line["http.response.status_code"] == 200


def test_request_without_traceparent_starts_a_new_trace(client: TestClient, capsys: pytest.CaptureFixture[str]) -> None:
    client.get("/greetings?name=Ren%20Football")

    [line] = access_log_lines(capsys)
    assert re.fullmatch(r"[0-9a-f]{32}", line["trace_id"])
    assert line["trace_id"] != "0" * 32


def test_service_name_comes_from_otel_service_name(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    monkeypatch.setenv("OTEL_SERVICE_NAME", "renamed-example")

    TestClient(create_app()).get("/greetings?name=Ren%20Football")

    [line] = access_log_lines(capsys)
    assert line["service"] == "renamed-example"


def test_never_logs_the_request_body_or_the_authorization_header(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    client.request(
        "GET",
        "/greetings?name=Ren%20Football",
        headers={"Authorization": "Bearer top-secret-token"},
        content="secret-body",
    )

    output = capsys.readouterr().out
    assert "top-secret-token" not in output
    assert "secret-body" not in output


@pytest.mark.usefixtures("client")
def test_logged_exception_carries_type_message_and_stacktrace(capsys: pytest.CaptureFixture[str]) -> None:
    try:
        raise RuntimeError("boom")
    except RuntimeError:
        logging.getLogger("python_example.tests").exception("greeting failed")

    [line] = [line for line in log_lines(capsys) if line["message"] == "greeting failed"]
    assert line["level"] == "ERROR"
    assert line["exception.type"] == "RuntimeError"
    assert line["exception.message"] == "boom"
    assert "raise RuntimeError" in line["exception.stacktrace"]
