# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Any

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app, ingestion_management_app
from support.contract import INGESTION_API, ingestion_api_violations
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.ingestion_batches import COMMIT, EURO_2024, WORLD_CUP_2022

from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter
from ingestion.domain.open_data_source import OpenDataFile

PROBLEM = "application/problem+json"


@pytest.fixture
def open_data() -> FakeOpenDataSource:
    source = FakeOpenDataSource()
    source.put_matches(COMMIT, 43, 106, [3857256, 3869685])
    source.put_matches(COMMIT, 55, 282, [3943043])
    return source


@pytest.fixture
def batches() -> FakeIngestionBatchQueue:
    return FakeIngestionBatchQueue()


@pytest.fixture
def management(open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue) -> TestClient:
    return TestClient(ingestion_management_app(open_data, batches, editions=[WORLD_CUP_2022, EURO_2024]))


def test_planning_an_edition_answers_202_with_what_it_kept(
    management: TestClient, batches: FakeIngestionBatchQueue
) -> None:
    response = management.post("/plans", params={"competition": 43, "season": 106})

    assert response.status_code == 202
    assert ingestion_api_violations("Planning", response.json()) == []
    assert response.json() == {
        "commit": COMMIT,
        "created": 2,
        "existing": 0,
        "editions": [{"competition": 43, "season": 106, "created": 2, "existing": 0}],
    }
    assert batches.list(IngestionBatchFilter(), 0, 50).total == 2


def test_planning_without_an_edition_plans_every_edition(management: TestClient) -> None:
    management.post("/plans", params={"competition": 43, "season": 106})

    response = management.post("/plans")

    assert response.status_code == 202
    assert ingestion_api_violations("Planning", response.json()) == []
    assert response.json() == {
        "commit": COMMIT,
        "created": 1,
        "existing": 2,
        "editions": [
            {"competition": 43, "season": 106, "created": 0, "existing": 2},
            {"competition": 55, "season": 282, "created": 1, "existing": 0},
        ],
    }


def test_planned_batches_show_on_the_read_api(management: TestClient, batches: FakeIngestionBatchQueue) -> None:
    management.post("/plans", params={"competition": 55, "season": 282})

    page = TestClient(ingestion_app(batches=batches)).get("/batches").json()

    assert ingestion_api_violations("IngestionBatchPage", page) == []
    assert [(item["match"], item["state"], item["attempts"], item["commit"]) for item in page["items"]] == [
        (3943043, "PENDING", 0, COMMIT)
    ]


def test_an_edition_the_service_does_not_ingest_answers_422(
    management: TestClient, batches: FakeIngestionBatchQueue
) -> None:
    response = management.post("/plans", params={"competition": 11, "season": 90})

    assert response.status_code == 422
    assert response.headers["content-type"] == PROBLEM
    assert ingestion_api_violations("Problem", response.json()) == []
    assert {key: value for key, value in response.json().items() if key != "traceId"} == {
        "type": "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/ingestion.unknown-edition.md",
        "title": "Unknown Edition",
        "status": 422,
        "detail": "The service does not ingest competition 11 season 90.",
        "code": "ingestion.unknown-edition",
        "instance": "/plans",
    }
    assert batches.list(IngestionBatchFilter(), 0, 50).total == 0


@pytest.mark.parametrize(
    ("params", "missing"),
    [({"competition": 43}, "season"), ({"season": 106}, "competition")],
    ids=["without season", "without competition"],
)
def test_an_edition_needs_both_competition_and_season(
    management: TestClient, params: dict[str, int], missing: str
) -> None:
    response = management.post("/plans", params=params)

    assert response.status_code == 400
    assert response.json()["code"] == "common.invalid-request"
    assert [error["parameter"] for error in response.json()["errors"]] == [missing]


@pytest.mark.parametrize(
    "params",
    [{"competition": -1, "season": 106}, {"competition": 43, "season": "world-cup"}],
    ids=["negative competition", "season as text"],
)
def test_refuses_an_id_that_is_not_a_statsbomb_id(management: TestClient, params: dict[str, Any]) -> None:
    response = management.post("/plans", params=params)

    assert response.status_code == 400
    assert response.json()["code"] == "common.invalid-request"


def test_an_unavailable_open_data_answers_503(batches: FakeIngestionBatchQueue) -> None:
    management = TestClient(
        ingestion_management_app(FakeOpenDataSource(available=False), batches, editions=[WORLD_CUP_2022])
    )

    response = management.post("/plans")

    assert response.status_code == 503
    assert response.headers["content-type"] == PROBLEM
    assert response.json()["code"] == "common.dependency-unavailable"
    assert batches.list(IngestionBatchFilter(), 0, 50).total == 0


def test_a_malformed_matches_file_answers_500_without_its_cause(batches: FakeIngestionBatchQueue) -> None:
    open_data = FakeOpenDataSource()
    open_data.put(COMMIT, OpenDataFile.matches(WORLD_CUP_2022), b'{"secret": "x"}')
    management = TestClient(
        ingestion_management_app(open_data, batches, editions=[WORLD_CUP_2022]), raise_server_exceptions=False
    )

    response = management.post("/plans")

    assert response.status_code == 500
    assert response.json()["code"] == "common.internal-error"
    assert "secret" not in response.text


def test_the_management_port_serves_neither_the_read_api_nor_the_health_checks(management: TestClient) -> None:
    assert [management.get(path).status_code for path in ("/batches", "/livez", "/readyz")] == [404, 404, 404]


def test_the_read_api_does_not_plan(client: TestClient) -> None:
    assert client.post("/plans").status_code == 404


def test_the_contract_serves_planning_only_on_the_management_port() -> None:
    assert INGESTION_API["paths"]["/plans"]["post"]["tags"] == ["management"]
