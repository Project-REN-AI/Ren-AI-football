# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Any

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app, ingestion_management_app
from support.contract import INGESTION_API, ingestion_api_violations
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, EURO_2024, NEXT_COMMIT, WORLD_CUP_2022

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
    [
        {"competition": -1, "season": 106},
        {"competition": 43, "season": "world-cup"},
        {"competition": 2**63, "season": 106},
        {"competition": 43, "season": 2**63},
    ],
    ids=["negative competition", "season as text", "competition past 64 bits", "season past 64 bits"],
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
    open_data.put_competitions(COMMIT, [WORLD_CUP_2022])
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


def test_planning_keeps_the_competitions_and_the_matches_read_as_raw_records(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    records, objects = FakeRawRecordStore(), FakeRawObjectStore()
    management = TestClient(
        ingestion_management_app(
            open_data, batches, editions=[WORLD_CUP_2022, EURO_2024], raw_records=records, raw_objects=objects
        )
    )
    api = TestClient(ingestion_app(batches=batches, raw_records=records, raw_objects=objects))

    management.post("/plans", params={"competition": 43, "season": 106})

    page = api.get("/raw-records").json()
    assert ingestion_api_violations("RawRecordPage", page) == []
    assert [
        (item["source"], item["kind"], item.get("competition"), item.get("season"), item["latest"]["version"])
        for item in page["items"]
    ] == [("statsbomb", "competitions", None, None, 1), ("statsbomb", "matches", 43, 106, 1)]
    assert [item["latest"]["commit"] for item in page["items"]] == [COMMIT, COMMIT]
    contents = [api.get(f"/raw-records/{item['id']}/versions/1/content").content for item in page["items"]]
    assert contents == [
        open_data.read(COMMIT, OpenDataFile.competitions()),
        open_data.read(COMMIT, OpenDataFile.matches(WORLD_CUP_2022)),
    ]


def test_replanning_the_same_files_keeps_no_new_version(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    records = FakeRawRecordStore()
    management = TestClient(
        ingestion_management_app(open_data, batches, editions=[WORLD_CUP_2022, EURO_2024], raw_records=records)
    )
    api = TestClient(ingestion_app(batches=batches, raw_records=records))

    management.post("/plans")
    management.post("/plans")

    page = api.get("/raw-records").json()
    assert [(item["kind"], item["latest"]["version"]) for item in page["items"]] == [
        ("competitions", 1),
        ("matches", 1),
        ("matches", 1),
    ]
    assert [api.get(f"/raw-records/{item['id']}/versions").json()["total"] for item in page["items"]] == [1, 1, 1]


def test_a_changed_matches_file_at_a_new_commit_keeps_a_second_version(batches: FakeIngestionBatchQueue) -> None:
    open_data, records = FakeOpenDataSource(), FakeRawRecordStore()
    open_data.put_matches(COMMIT, 43, 106, [3857256])
    open_data.put_matches(NEXT_COMMIT, 43, 106, [3857256, 3869685])
    api = TestClient(ingestion_app(batches=batches, raw_records=records))
    for commit in (COMMIT, NEXT_COMMIT):
        TestClient(
            ingestion_management_app(open_data, batches, commit=commit, editions=[WORLD_CUP_2022], raw_records=records)
        ).post("/plans")

    [matches] = api.get("/raw-records", params={"kind": "matches"}).json()["items"]

    versions = api.get(f"/raw-records/{matches['id']}/versions").json()
    assert [(item["version"], item["commit"]) for item in versions["items"]] == [(1, COMMIT), (2, NEXT_COMMIT)]


def test_an_unavailable_object_store_answers_503_keeping_no_batch(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    management = TestClient(
        ingestion_management_app(
            open_data, batches, editions=[WORLD_CUP_2022], raw_objects=FakeRawObjectStore(available=False)
        )
    )

    response = management.post("/plans")

    assert response.status_code == 503
    assert response.json()["code"] == "common.dependency-unavailable"
    assert batches.list(IngestionBatchFilter(), 0, 50).total == 0
