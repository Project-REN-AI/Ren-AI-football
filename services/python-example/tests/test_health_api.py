# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json

import pytest
from fastapi.testclient import TestClient
from opentelemetry.sdk.trace.export import SimpleSpanProcessor
from opentelemetry.sdk.trace.export.in_memory_span_exporter import InMemorySpanExporter

from python_example.api.app import create_app
from python_example.telemetry import configure_telemetry

HEALTH_PATHS = ["/livez", "/readyz"]


def logged_messages(capsys: pytest.CaptureFixture[str]) -> list[str]:
    return [json.loads(line)["message"] for line in capsys.readouterr().out.splitlines()]


@pytest.fixture
def exported_spans() -> InMemorySpanExporter:
    return InMemorySpanExporter()


@pytest.fixture
def traced_client(exported_spans: InMemorySpanExporter) -> TestClient:
    telemetry = configure_telemetry()
    telemetry.tracer_provider.add_span_processor(SimpleSpanProcessor(exported_spans))
    return TestClient(create_app(telemetry))


@pytest.mark.parametrize("path", HEALTH_PATHS)
def test_health_check_answers_ok(client: TestClient, path: str) -> None:
    response = client.get(path)

    assert response.status_code == 200


@pytest.mark.parametrize("path", HEALTH_PATHS)
def test_health_check_writes_no_access_log(client: TestClient, capsys: pytest.CaptureFixture[str], path: str) -> None:
    client.get(path)

    assert "request completed" not in logged_messages(capsys)


@pytest.mark.parametrize("path", HEALTH_PATHS)
def test_health_check_exports_no_span(
    traced_client: TestClient, exported_spans: InMemorySpanExporter, path: str
) -> None:
    traced_client.get(path)

    assert exported_spans.get_finished_spans() == ()


def test_other_routes_still_export_spans(traced_client: TestClient, exported_spans: InMemorySpanExporter) -> None:
    traced_client.get("/greetings?name=Ren%20Football")

    assert exported_spans.get_finished_spans() != ()


def test_access_log_still_covers_paths_that_only_start_like_a_health_check(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    client.get("/livez/extra")

    assert "request completed" in logged_messages(capsys)


@pytest.mark.parametrize("path", ["/greetings/livez", "/greetings/readyz"])
def test_paths_that_only_end_like_a_health_check_still_export_spans(
    traced_client: TestClient, exported_spans: InMemorySpanExporter, path: str
) -> None:
    traced_client.get(path)

    assert exported_spans.get_finished_spans() != ()


@pytest.mark.parametrize("variable", ["OTEL_PYTHON_FASTAPI_EXCLUDED_URLS", "OTEL_PYTHON_EXCLUDED_URLS"])
def test_otel_excluded_urls_still_apply_alongside_the_health_checks(
    monkeypatch: pytest.MonkeyPatch, exported_spans: InMemorySpanExporter, variable: str
) -> None:
    monkeypatch.setenv(variable, "greetings")
    telemetry = configure_telemetry()
    telemetry.tracer_provider.add_span_processor(SimpleSpanProcessor(exported_spans))
    client = TestClient(create_app(telemetry))

    client.get("/greetings?name=Ren%20Football")
    client.get("/livez")

    assert exported_spans.get_finished_spans() == ()
