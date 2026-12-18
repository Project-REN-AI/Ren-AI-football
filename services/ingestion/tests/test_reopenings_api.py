# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from uuid import UUID

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app, ingestion_management_app
from support.contract import INGESTION_API, ingestion_api_violations
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.ingestion_batches import EURO_2024, ingestion_batch

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState

PROBLEM = "application/problem+json"
FAILED = ingestion_batch(1, state=IngestionBatchState.FAILED, attempts=3, reason="events answered 503")
REJECTED = ingestion_batch(2, edition=EURO_2024, state=IngestionBatchState.REJECTED, attempts=1, reason="broken")
INGESTED = ingestion_batch(3, state=IngestionBatchState.INGESTED, attempts=1)
PENDING = ingestion_batch(4, attempts=1, reason="events answered 503")


@pytest.fixture
def batches() -> FakeIngestionBatchQueue:
    return FakeIngestionBatchQueue([FAILED, REJECTED, INGESTED, PENDING])


@pytest.fixture
def management(batches: FakeIngestionBatchQueue) -> TestClient:
    return TestClient(ingestion_management_app(FakeOpenDataSource(), batches))


def test_reopening_a_failed_batch_answers_it_pending_without_attempts(
    management: TestClient, batches: FakeIngestionBatchQueue
) -> None:
    response = management.post(f"/batches/{FAILED.id}/reopening")

    assert response.status_code == 200
    assert ingestion_api_violations("IngestionBatch", response.json()) == []
    assert response.json() == {
        "id": str(FAILED.id),
        "match": 1,
        "competition": 43,
        "season": 106,
        "commit": FAILED.commit,
        "state": "PENDING",
        "attempts": 0,
    }
    assert batches.get(FAILED.id) == ingestion_batch(1)


@pytest.mark.parametrize("batch", [INGESTED, PENDING], ids=["ingested", "pending"])
def test_reopening_a_batch_neither_failed_nor_rejected_answers_409_and_keeps_it(
    management: TestClient, batches: FakeIngestionBatchQueue, batch: IngestionBatch
) -> None:
    response = management.post(f"/batches/{batch.id}/reopening")

    assert (response.status_code, response.headers["content-type"]) == (409, PROBLEM)
    assert ingestion_api_violations("Problem", response.json()) == []
    assert response.json()["code"] == "ingestion.batch-not-reopenable"
    assert response.json()["title"] == "Ingestion Batch Not Reopenable"
    assert response.json()["instance"] == f"/batches/{batch.id}/reopening"
    assert str(batch.id) in response.json()["detail"]
    assert batches.get(batch.id) == batch


def test_reopening_an_id_no_batch_has_answers_404(management: TestClient) -> None:
    response = management.post(f"/batches/{UUID(int=9)}/reopening")

    assert (response.status_code, response.json()["code"]) == (404, "ingestion.batch-not-found")


def test_reopening_an_id_that_is_not_a_uuid_is_an_invalid_request_naming_it(management: TestClient) -> None:
    response = management.post("/batches/42/reopening")

    assert response.status_code == 400
    assert response.json()["errors"][0]["parameter"] == "id"


@pytest.mark.parametrize("batch", [FAILED, REJECTED], ids=["failed", "rejected"])
def test_reopening_a_state_answers_how_many_it_reopened_and_reopens_only_them(
    management: TestClient, batches: FakeIngestionBatchQueue, batch: IngestionBatch
) -> None:
    response = management.post("/reopenings", params={"state": batch.state.value})

    assert response.status_code == 200
    assert ingestion_api_violations("Reopening", response.json()) == []
    assert response.json() == {"state": batch.state.value, "reopened": 1}
    assert batches.get(batch.id).state is IngestionBatchState.PENDING
    assert [batches.get(other.id) for other in (FAILED, REJECTED) if other is not batch] == [
        other for other in (FAILED, REJECTED) if other is not batch
    ]


@pytest.mark.parametrize("state", ["PENDING", "INGESTED"])
def test_reopening_a_state_neither_failed_nor_rejected_answers_409_and_keeps_every_batch(
    management: TestClient, batches: FakeIngestionBatchQueue, state: str
) -> None:
    response = management.post("/reopenings", params={"state": state})

    assert (response.status_code, response.headers["content-type"]) == (409, PROBLEM)
    assert response.json()["code"] == "ingestion.batch-not-reopenable"
    assert response.json()["instance"] == "/reopenings"
    assert [batches.get(batch.id) for batch in (FAILED, REJECTED, INGESTED, PENDING)] == [
        FAILED,
        REJECTED,
        INGESTED,
        PENDING,
    ]


@pytest.mark.parametrize("params", [{}, {"state": "LOST"}], ids=["missing", "unknown"])
def test_reopening_without_a_known_state_is_an_invalid_request_naming_it(
    management: TestClient, params: dict[str, str]
) -> None:
    response = management.post("/reopenings", params=params)

    assert response.status_code == 400
    assert response.json()["errors"][0]["parameter"] == "state"


def test_the_read_api_does_not_reopen() -> None:
    client = TestClient(ingestion_app(batches=FakeIngestionBatchQueue([FAILED])))

    assert [
        client.post(f"/batches/{FAILED.id}/reopening").status_code,
        client.post("/reopenings", params={"state": "FAILED"}).status_code,
    ] == [404, 404]


def test_the_contract_serves_the_reopenings_only_on_the_management_port() -> None:
    assert [INGESTION_API["paths"][path]["post"]["tags"] for path in ("/batches/{id}/reopening", "/reopenings")] == [
        ["management"],
        ["management"],
    ]
