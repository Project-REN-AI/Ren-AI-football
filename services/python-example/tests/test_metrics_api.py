# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient
from opentelemetry.sdk.metrics.export import HistogramDataPoint, InMemoryMetricReader, Metric

from python_example.api.app import create_app


@pytest.fixture
def reader() -> InMemoryMetricReader:
    return InMemoryMetricReader()


@pytest.fixture
def metered_client(reader: InMemoryMetricReader) -> Iterator[TestClient]:
    with TestClient(create_app(metric_readers=[reader])) as client:
        yield client


def exported_metrics(reader: InMemoryMetricReader) -> dict[str, Metric]:
    data = reader.get_metrics_data()
    assert data is not None
    return {
        metric.name: metric
        for resource_metrics in data.resource_metrics
        for scope_metrics in resource_metrics.scope_metrics
        for metric in scope_metrics.metrics
    }


def test_request_duration_is_recorded_by_route_template_method_and_status(
    metered_client: TestClient, reader: InMemoryMetricReader
) -> None:
    metered_client.get("/greetings/Scout")

    duration = exported_metrics(reader)["http.server.request.duration"]
    assert duration.unit == "s"
    [point] = duration.data.data_points
    assert isinstance(point, HistogramDataPoint)
    assert point.count == 1
    assert point.attributes is not None
    assert point.attributes["http.route"] == "/greetings/{name}"
    assert point.attributes["http.request.method"] == "GET"
    assert point.attributes["http.response.status_code"] == 200


def test_request_duration_never_carries_the_raw_path(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings/Scout")
    metered_client.get("/greetings/Ren")

    [point] = exported_metrics(reader)["http.server.request.duration"].data.data_points
    assert isinstance(point, HistogramDataPoint)
    assert point.count == 2
    assert point.attributes is not None
    assert "Scout" not in str(dict(point.attributes))
    assert "url.path" not in point.attributes


def test_python_runtime_metrics_are_exported(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings/Scout")

    names = exported_metrics(reader).keys()
    assert {"process.memory.usage", "process.cpu.time", "cpython.gc.collections"} <= names
    assert not [name for name in names if name.startswith("system.")]


def test_metrics_carry_the_service_name(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings/Scout")

    data = reader.get_metrics_data()
    assert data is not None
    assert {rm.resource.attributes["service.name"] for rm in data.resource_metrics} == {"python-example"}
