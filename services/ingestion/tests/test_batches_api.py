# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime
from typing import Any

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app
from support.contract import INGESTION_API, ingestion_api_violations
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.ingestion_batches import COMMIT, EURO_2024, ingestion_batch

from ingestion.domain.ingestion_batch import IngestionBatchState

FAILED = ingestion_batch(
    2,
    match=3869685,
    edition=EURO_2024,
    state=IngestionBatchState.FAILED,
    attempts=3,
    reason="The events of the Match answered 503.",
    next_attempt_at=datetime(2026, 12, 14, 15, 30, tzinfo=UTC),
)
PENDING = ingestion_batch(1, match=3857256)
INGESTED = ingestion_batch(3, match=3869100, edition=EURO_2024, state=IngestionBatchState.INGESTED)


@pytest.fixture
def batches_client() -> TestClient:
    return TestClient(ingestion_app(batches=FakeIngestionBatchQueue([FAILED, PENDING, INGESTED])))


def test_an_empty_queue_lists_an_empty_page(client: TestClient) -> None:
    response = client.get("/batches")

    assert response.status_code == 200
    assert response.json() == {"items": [], "offset": 0, "limit": 50, "total": 0}
    assert ingestion_api_violations("IngestionBatchPage", response.json()) == []


def test_lists_the_batches_by_match_in_the_contract(batches_client: TestClient) -> None:
    response = batches_client.get("/batches")

    assert response.status_code == 200
    page = response.json()
    assert ingestion_api_violations("IngestionBatchPage", page) == []
    assert [item["match"] for item in page["items"]] == [3857256, 3869100, 3869685]
    assert page["total"] == 3


def test_a_batch_carries_every_field_and_omits_the_absent_ones(batches_client: TestClient) -> None:
    items = {item["match"]: item for item in batches_client.get("/batches").json()["items"]}

    assert items[3869685] == {
        "id": str(FAILED.id),
        "match": 3869685,
        "competition": 55,
        "season": 282,
        "commit": COMMIT,
        "state": "FAILED",
        "attempts": 3,
        "reason": "The events of the Match answered 503.",
        "nextAttemptAt": "2026-12-14T15:30:00Z",
    }
    assert set(items[3857256]) == {"id", "match", "competition", "season", "commit", "state", "attempts"}


@pytest.mark.parametrize(
    ("query", "matches"),
    [
        ("competition=55&season=282", [3869100, 3869685]),
        ("state=PENDING", [3857256]),
        ("competition=55&state=INGESTED", [3869100]),
        ("season=1", []),
    ],
    ids=["edition", "state", "competition and state", "nothing kept"],
)
def test_lists_only_the_batches_the_filters_keep(batches_client: TestClient, query: str, matches: list[int]) -> None:
    page = batches_client.get(f"/batches?{query}").json()

    assert ingestion_api_violations("IngestionBatchPage", page) == []
    assert ([item["match"] for item in page["items"]], page["total"]) == (matches, len(matches))


def test_pages_with_offset_and_limit_and_echoes_them(batches_client: TestClient) -> None:
    page = batches_client.get("/batches?offset=1&limit=1").json()

    assert ingestion_api_violations("IngestionBatchPage", page) == []
    assert page == {**page, "offset": 1, "limit": 1, "total": 3}
    assert [item["match"] for item in page["items"]] == [3869100]


@pytest.mark.parametrize(
    ("query", "parameter"),
    [
        ("limit=201", "limit"),
        ("limit=0", "limit"),
        ("offset=-1", "offset"),
        ("state=RUNNING", "state"),
        ("competition=-1", "competition"),
        ("season=-5", "season"),
    ],
)
def test_a_parameter_outside_the_contract_is_an_invalid_request(
    batches_client: TestClient, query: str, parameter: str
) -> None:
    response = batches_client.get(f"/batches?{query}")

    assert response.status_code == 400
    assert response.json()["code"] == "common.invalid-request"
    assert [error["parameter"] for error in response.json()["errors"]] == [parameter]


def test_returns_one_batch_by_id_in_the_contract(batches_client: TestClient) -> None:
    response = batches_client.get(f"/batches/{FAILED.id}")

    assert response.status_code == 200
    assert ingestion_api_violations("IngestionBatch", response.json()) == []
    assert response.json()["match"] == 3869685


def test_an_unknown_id_is_the_batch_not_found_problem_in_the_contract(batches_client: TestClient) -> None:
    response = batches_client.get("/batches/6f0c3b8a-2d4e-4f1a-9b7c-5e8d0a1f2b3c")

    assert response.status_code == 404
    assert response.json()["code"] == "ingestion.batch-not-found"
    assert ingestion_api_violations("Problem", response.json()) == []


def test_an_id_that_is_not_a_uuid_is_an_invalid_request_naming_it(batches_client: TestClient) -> None:
    response = batches_client.get("/batches/42")

    assert response.status_code == 400
    assert response.json()["errors"][0]["parameter"] == "id"


def test_the_contract_examples_are_valid() -> None:
    operations = [operation for path in INGESTION_API["paths"].values() for operation in path.values()]
    examples: list[tuple[str, Any]] = []
    for operation in operations:
        for status, response in operation["responses"].items():
            for media in _resolved(response).get("content", {}).values():
                schema = media["schema"]["$ref"].rsplit("/", 1)[-1]
                examples += [(f"{status} {schema}", example["value"]) for example in media.get("examples", {}).values()]

    assert examples
    assert [(name, ingestion_api_violations(name.split()[1], value)) for name, value in examples] == [
        (name, []) for name, _ in examples
    ]


def _resolved(response: dict[str, Any]) -> dict[str, Any]:
    if "$ref" not in response:
        return response
    resolved: dict[str, Any] = INGESTION_API["components"]["responses"][response["$ref"].rsplit("/", 1)[-1]]
    return resolved
