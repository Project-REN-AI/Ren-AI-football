# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient
from opentelemetry.sdk.metrics.export import HistogramDataPoint, InMemoryMetricReader, MetricsData
from opentelemetry.util.types import Attributes

from python_example.api.app import create_app
from python_example.telemetry import configure_telemetry

REQUEST_DURATION = "http.server.request.duration"
PARAMETERIZED_ROUTE = "/players/{player_id}"


def read_player(player_id: str) -> dict[str, str]:
    return {"id": player_id}


@pytest.fixture
def reader() -> InMemoryMetricReader:
    return InMemoryMetricReader()


@pytest.fixture
def metered_client(reader: InMemoryMetricReader) -> Iterator[TestClient]:
    app = create_app(configure_telemetry(metric_readers=[reader]))
    app.get(PARAMETERIZED_ROUTE)(read_player)
    with TestClient(app) as client:
        yield client


def metrics_data(reader: InMemoryMetricReader) -> MetricsData:
    data = reader.get_metrics_data()
    assert data is not None
    return data


def metric_names(reader: InMemoryMetricReader) -> set[str]:
    return {
        metric.name
        for resource_metrics in metrics_data(reader).resource_metrics
        for scope_metrics in resource_metrics.scope_metrics
        for metric in scope_metrics.metrics
    }


def request_duration_points(reader: InMemoryMetricReader) -> list[tuple[int, Attributes]]:
    return [
        (point.count, point.attributes)
        for resource_metrics in metrics_data(reader).resource_metrics
        for scope_metrics in resource_metrics.scope_metrics
        for metric in scope_metrics.metrics
        if metric.name == REQUEST_DURATION and metric.unit == "s"
        for point in metric.data.data_points
        if isinstance(point, HistogramDataPoint)
    ]


def test_request_duration_is_recorded_by_route_template_method_and_status(
    metered_client: TestClient, reader: InMemoryMetricReader
) -> None:
    metered_client.get("/players/Ren%20Football")

    [(count, attributes)] = request_duration_points(reader)
    assert count == 1
    assert attributes is not None
    assert attributes["http.route"] == PARAMETERIZED_ROUTE
    assert attributes["http.request.method"] == "GET"
    assert attributes["http.response.status_code"] == 200


def test_request_duration_never_carries_the_raw_path(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/players/Ren%20Football")
    metered_client.get("/players/Ren")

    [(count, attributes)] = request_duration_points(reader)
    assert count == 2
    assert attributes is not None
    assert not [value for value in attributes.values() if "Ren Football" in str(value) or "Ren" in str(value)]


@pytest.mark.parametrize("path", ["/livez", "/readyz"])
def test_health_checks_record_no_request_duration(
    metered_client: TestClient, reader: InMemoryMetricReader, path: str
) -> None:
    metered_client.get(path)
    metered_client.get("/greetings", params={"name": "Ren Football"})

    [(count, attributes)] = request_duration_points(reader)
    assert count == 1
    assert attributes is not None
    assert attributes["http.route"] == "/greetings"


def test_greetings_duration_never_carries_the_query_string(
    metered_client: TestClient, reader: InMemoryMetricReader
) -> None:
    metered_client.get("/greetings", params={"name": "Ren Football"})
    metered_client.get("/greetings", params={"name": "Ren"})

    [(count, attributes)] = request_duration_points(reader)
    assert count == 2
    assert attributes is not None
    assert attributes["http.route"] == "/greetings"
    assert not [value for value in attributes.values() if "Ren Football" in str(value) or "Ren" in str(value)]


def test_request_duration_is_the_only_http_metric(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings", params={"name": "Ren Football"})

    assert {name for name in metric_names(reader) if name.startswith("http.")} == {REQUEST_DURATION}


def test_python_runtime_metrics_are_exported(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings", params={"name": "Ren Football"})

    names = metric_names(reader)
    assert {"process.memory.usage", "process.cpu.time", "cpython.gc.collections"} <= names
    assert not [name for name in names if name.startswith("system.")]


def test_metrics_carry_the_service_name(metered_client: TestClient, reader: InMemoryMetricReader) -> None:
    metered_client.get("/greetings", params={"name": "Ren Football"})

    assert {rm.resource.attributes["service.name"] for rm in metrics_data(reader).resource_metrics} == {
        "python-example"
    }
