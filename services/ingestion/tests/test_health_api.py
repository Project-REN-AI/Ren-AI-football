# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json

import pytest
from fastapi.testclient import TestClient
from opentelemetry.sdk.trace.export import SimpleSpanProcessor
from opentelemetry.sdk.trace.export.in_memory_span_exporter import InMemorySpanExporter
from support.app import ingestion_app
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore

from ingestion.telemetry import configure_telemetry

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
    return TestClient(ingestion_app(telemetry))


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
    traced_client.get("/batches?offset=1")

    assert exported_spans.get_finished_spans() != ()


def test_access_log_still_covers_paths_that_only_start_like_a_health_check(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    client.get("/livez/extra")

    assert "request completed" in logged_messages(capsys)


@pytest.mark.parametrize("path", ["/batches/livez", "/batches/readyz"])
def test_paths_that_only_end_like_a_health_check_still_export_spans(
    traced_client: TestClient, exported_spans: InMemorySpanExporter, path: str
) -> None:
    traced_client.get(path)

    assert exported_spans.get_finished_spans() != ()


@pytest.mark.parametrize("variable", ["OTEL_PYTHON_FASTAPI_EXCLUDED_URLS", "OTEL_PYTHON_EXCLUDED_URLS"])
def test_otel_excluded_urls_still_apply_alongside_the_health_checks(
    monkeypatch: pytest.MonkeyPatch, exported_spans: InMemorySpanExporter, variable: str
) -> None:
    monkeypatch.setenv(variable, "batches")
    telemetry = configure_telemetry()
    telemetry.tracer_provider.add_span_processor(SimpleSpanProcessor(exported_spans))
    client = TestClient(ingestion_app(telemetry))

    client.get("/batches?offset=1")
    client.get("/livez")

    assert exported_spans.get_finished_spans() == ()


def test_is_ready_while_the_batch_queue_and_the_raw_record_store_answer() -> None:
    client = TestClient(ingestion_app(batches=FakeIngestionBatchQueue(), raw_records=FakeRawRecordStore()))

    assert client.get("/readyz").status_code == 200


@pytest.mark.parametrize(
    ("batches", "raw_records"),
    [
        (FakeIngestionBatchQueue(reachable=False), FakeRawRecordStore()),
        (FakeIngestionBatchQueue(), FakeRawRecordStore(reachable=False)),
    ],
    ids=["batch queue down", "raw record store down"],
)
def test_is_not_ready_but_still_live_while_a_database_does_not_answer(
    batches: FakeIngestionBatchQueue, raw_records: FakeRawRecordStore
) -> None:
    client = TestClient(ingestion_app(batches=batches, raw_records=raw_records))

    readiness = client.get("/readyz")

    assert (readiness.status_code, client.get("/livez").status_code) == (503, 200)
    assert readiness.json()["code"] == "common.dependency-unavailable"


def test_stays_ready_while_the_object_store_does_not_answer() -> None:
    client = TestClient(ingestion_app(raw_objects=FakeRawObjectStore(available=False)))

    assert client.get("/readyz").status_code == 200
