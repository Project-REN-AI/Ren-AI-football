# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import Any
from uuid import UUID

import pytest
from fastapi.testclient import TestClient
from support.app import ingestion_app
from support.contract import ingestion_api_violations
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, NEXT_COMMIT, WORLD_CUP_2022
from support.open_data_samples import BROKEN_EVENTS_ERROR, SCHEMAS, encoded, lineups
from support.raw_records import FIRST, FIRST_CONTENT, SECOND, SECOND_CONTENT

from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind
from ingestion.domain.raw_record import STATSBOMB, RawObject, RawRecordKey
from ingestion.domain.raw_record_keeping import RawRecordKeeping

PROBLEM = "application/problem+json"
MATCH = 3857256
EVENTS = OpenDataFile.of_match(OpenDataFileKind.EVENTS, MATCH)
EVENTS_ID = RawRecordKey(STATSBOMB, EVENTS).id
LINEUPS = OpenDataFile.of_match(OpenDataFileKind.LINEUPS, MATCH)
LINEUPS_ID = RawRecordKey(STATSBOMB, LINEUPS).id
LINEUPS_CONTENT = encoded(lineups(MATCH))
LINEUPS_OBJECT = RawObject.of(LINEUPS_CONTENT)
PASSED = {"passed": True}
BROKEN_EVENTS = {"passed": False, "error": BROKEN_EVENTS_ERROR}
UNKNOWN = UUID("6f0c3b8a-2d4e-4f1a-9b7c-5e8d0a1f2b3c")


@pytest.fixture
def objects() -> FakeRawObjectStore:
    return FakeRawObjectStore()


@pytest.fixture
def api(objects: FakeRawObjectStore) -> TestClient:
    records = FakeRawRecordStore()
    keeping = RawRecordKeeping(objects, records, SCHEMAS)
    keeping.keep(OpenDataFile.competitions(), COMMIT, b"[]")
    keeping.keep(OpenDataFile.matches(WORLD_CUP_2022), COMMIT, b'[{"match_id": 3857256}]')
    keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)
    keeping.keep(EVENTS, NEXT_COMMIT, SECOND_CONTENT)
    keeping.keep(LINEUPS, COMMIT, LINEUPS_CONTENT)
    keeping.keep(OpenDataFile.of_match(OpenDataFileKind.EVENTS, 3869685), COMMIT, FIRST_CONTENT)
    return TestClient(ingestion_app(raw_records=records, raw_objects=objects))


def version(number: int, commit: str, kept: RawObject, validation: dict[str, Any]) -> dict[str, Any]:
    return {"version": number, "commit": commit, "sha256": kept.sha256, "size": kept.size, "validation": validation}


def test_lists_the_raw_records_of_a_match_with_their_latest_version(api: TestClient) -> None:
    response = api.get("/raw-records", params={"match": MATCH})

    assert response.status_code == 200
    assert ingestion_api_violations("RawRecordPage", response.json()) == []
    assert response.json() == {
        "items": [
            {
                "id": str(EVENTS_ID),
                "source": "statsbomb",
                "kind": "events",
                "match": MATCH,
                "latest": version(2, NEXT_COMMIT, SECOND, BROKEN_EVENTS),
            },
            {
                "id": str(LINEUPS_ID),
                "source": "statsbomb",
                "kind": "lineups",
                "match": MATCH,
                "latest": version(1, COMMIT, LINEUPS_OBJECT, PASSED),
            },
        ],
        "offset": 0,
        "limit": 50,
        "total": 2,
    }


def test_lists_every_raw_record_by_kind_with_the_ids_of_each_kind(api: TestClient) -> None:
    response = api.get("/raw-records", params={"limit": 3})

    assert ingestion_api_violations("RawRecordPage", response.json()) == []
    assert [
        {key: item.get(key) for key in ("kind", "competition", "season", "match")} for item in response.json()["items"]
    ] == [
        {"kind": "competitions", "competition": None, "season": None, "match": None},
        {"kind": "events", "competition": None, "season": None, "match": 3857256},
        {"kind": "events", "competition": None, "season": None, "match": 3869685},
    ]
    assert response.json()["total"] == 5


def test_lists_the_raw_records_of_a_kind(api: TestClient) -> None:
    response = api.get("/raw-records", params={"kind": "matches"})

    assert ingestion_api_violations("RawRecordPage", response.json()) == []
    assert [(item["kind"], item["competition"], item["season"]) for item in response.json()["items"]] == [
        ("matches", 43, 106)
    ]


def test_lists_the_versions_of_a_raw_record_from_the_first(api: TestClient) -> None:
    response = api.get(f"/raw-records/{EVENTS_ID}/versions")

    assert response.status_code == 200
    assert ingestion_api_violations("RawRecordVersionPage", response.json()) == []
    assert response.json() == {
        "items": [
            version(1, COMMIT, FIRST, BROKEN_EVENTS),
            version(2, NEXT_COMMIT, SECOND, BROKEN_EVENTS),
        ],
        "offset": 0,
        "limit": 50,
        "total": 2,
    }


def test_pages_the_versions_of_a_raw_record(api: TestClient) -> None:
    response = api.get(f"/raw-records/{EVENTS_ID}/versions", params={"offset": 1, "limit": 1})

    assert ingestion_api_violations("RawRecordVersionPage", response.json()) == []
    assert ([item["version"] for item in response.json()["items"]], response.json()["total"]) == ([2], 2)


@pytest.mark.parametrize(("number", "content"), [(1, FIRST_CONTENT), (2, SECOND_CONTENT)])
def test_serves_the_content_of_each_version_byte_for_byte(api: TestClient, number: int, content: bytes) -> None:
    response = api.get(f"/raw-records/{EVENTS_ID}/versions/{number}/content")

    assert response.status_code == 200
    assert response.headers["content-type"] == "application/json"
    assert response.content == content


@pytest.mark.parametrize(
    ("path", "detail"),
    [
        (f"/raw-records/{UNKNOWN}/versions", f"No Raw Record has the id {UNKNOWN}."),
        (f"/raw-records/{UNKNOWN}/versions/1/content", f"No Raw Record has the id {UNKNOWN}."),
        (f"/raw-records/{EVENTS_ID}/versions/3/content", f"The Raw Record {EVENTS_ID} has no version 3."),
    ],
    ids=["versions of an unknown record", "content of an unknown record", "content of an unknown version"],
)
def test_an_unknown_raw_record_or_version_answers_404(api: TestClient, path: str, detail: str) -> None:
    response = api.get(path)

    assert response.status_code == 404
    assert response.headers["content-type"] == PROBLEM
    assert ingestion_api_violations("Problem", response.json()) == []
    assert {key: value for key, value in response.json().items() if key != "traceId"} == {
        "type": "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/ingestion.raw-record-not-found.md",
        "title": "Raw Record Not Found",
        "status": 404,
        "detail": detail,
        "code": "ingestion.raw-record-not-found",
        "instance": path,
    }


@pytest.mark.parametrize(
    ("path", "params", "parameter"),
    [
        ("/raw-records", {"kind": "photos"}, "kind"),
        ("/raw-records", {"match": -1}, "match"),
        ("/raw-records", {"limit": 201}, "limit"),
        ("/raw-records/not-a-uuid/versions", {}, "id"),
        (f"/raw-records/{EVENTS_ID}/versions", {"offset": -1}, "offset"),
        (f"/raw-records/{EVENTS_ID}/versions/0/content", {}, "version"),
    ],
    ids=["unknown kind", "negative match", "limit too big", "id not a uuid", "negative offset", "version 0"],
)
def test_refuses_an_invalid_parameter(api: TestClient, path: str, params: dict[str, Any], parameter: str) -> None:
    response = api.get(path, params=params)

    assert response.status_code == 400
    assert response.json()["code"] == "common.invalid-request"
    assert [error["parameter"] for error in response.json()["errors"]] == [parameter]


def test_an_unavailable_object_store_answers_503_for_the_content(api: TestClient, objects: FakeRawObjectStore) -> None:
    objects.available = False

    response = api.get(f"/raw-records/{EVENTS_ID}/versions/1/content")

    assert response.status_code == 503
    assert response.headers["content-type"] == PROBLEM
    assert response.json()["code"] == "common.dependency-unavailable"
    assert api.get(f"/raw-records/{EVENTS_ID}/versions").status_code == 200


INT64_MAX = 2**63 - 1


@pytest.mark.parametrize(
    ("path", "params", "parameter"),
    [
        ("/raw-records", {"match": INT64_MAX + 1}, "match"),
        ("/raw-records", {"offset": INT64_MAX + 1}, "offset"),
        (f"/raw-records/{EVENTS_ID}/versions", {"offset": INT64_MAX + 1}, "offset"),
        (f"/raw-records/{EVENTS_ID}/versions/{INT64_MAX + 1}/content", {}, "version"),
        ("/batches", {"competition": INT64_MAX + 1}, "competition"),
        ("/batches", {"season": INT64_MAX + 1}, "season"),
        ("/batches", {"offset": INT64_MAX + 1}, "offset"),
    ],
    ids=["match", "offset", "versions offset", "version", "batch competition", "batch season", "batch offset"],
)
def test_refuses_an_integer_past_64_bits(api: TestClient, path: str, params: dict[str, Any], parameter: str) -> None:
    response = api.get(path, params=params)

    assert response.status_code == 400
    assert [error["parameter"] for error in response.json()["errors"]] == [parameter]


@pytest.mark.parametrize(
    ("path", "params", "status"),
    [
        ("/raw-records", {"match": INT64_MAX, "offset": INT64_MAX}, 200),
        (f"/raw-records/{EVENTS_ID}/versions", {"offset": INT64_MAX}, 200),
        (f"/raw-records/{EVENTS_ID}/versions/{INT64_MAX}/content", {}, 404),
        ("/batches", {"competition": INT64_MAX, "season": INT64_MAX, "offset": INT64_MAX}, 200),
    ],
    ids=["raw records", "versions", "content", "batches"],
)
def test_takes_the_largest_64_bit_integer(api: TestClient, path: str, params: dict[str, Any], status: int) -> None:
    assert api.get(path, params=params).status_code == status
