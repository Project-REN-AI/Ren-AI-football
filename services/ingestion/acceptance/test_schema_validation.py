# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import Sequence
from typing import Any, Protocol

from fastapi.testclient import TestClient
from pytest_bdd import given, parsers, scenarios, then, when

scenarios("schema_validation.feature")

EDITION = re.compile(r"competition (\d+) season (\d+)")
EVENTS_WITHOUT_INDEX = b'[{"id": "5f6cae0c-cdd6-4a32-baaa-0ead81f4e10d", "period": 1}]'


class OpenDataUnderTest(Protocol):
    def put_matches(self, commit: str, competition: int, season: int, matches: Sequence[int]) -> None:
        """Serve, at ``commit``, the matches file of the edition listing ``matches``."""

    def put_match(self, commit: str, match: int) -> None:
        """Serve, at ``commit``, the events, the lineups and the 360 of ``match``, each in the shape of its
        schema."""

    def put_match_file(self, commit: str, kind: str, match: int, content: bytes) -> None:
        """Serve, at ``commit``, ``content`` as the ``kind`` file of ``match``."""


class ServiceUnderTest(Protocol):
    @property
    def open_data(self) -> OpenDataUnderTest:
        """The StatsBomb Open Data the service reads."""

    def configure(self, *, commit: str | None = None, editions: Sequence[tuple[int, int]] | None = None) -> None:
        """Restart the service with the Open Data ``commit`` and the ``editions`` it ingests, keeping what the
        service holds and the configuration left out."""

    def api(self) -> TestClient:
        """A client of the read API of the service."""

    def management(self) -> TestClient:
        """A client of the management port of the service."""

    def work(self) -> None:
        """Let the workers of the service ingest every Ingestion Batch due, until none is left."""


def _matches(listed: str) -> list[int]:
    return [int(match) for match in re.split(r", | and ", listed)]


def _batch_of(ingestion_service: ServiceUnderTest, match: int) -> dict[str, object]:
    response = ingestion_service.api().get("/batches", params={"limit": 200})
    assert response.status_code == 200
    [batch] = [batch for batch in response.json()["items"] if batch["match"] == match]
    return dict(batch)


def _raw_records_of(ingestion_service: ServiceUnderTest, match: int, kind: str | None = None) -> list[dict[str, Any]]:
    params: dict[str, str | int] = {"match": match, "limit": 200}
    if kind is not None:
        params["kind"] = kind
    response = ingestion_service.api().get("/raw-records", params=params)
    assert response.status_code == 200
    items: list[dict[str, Any]] = response.json()["items"]
    return items


@given(parsers.parse("the service ingests {editions}"))
def service_ingests(ingestion_service: ServiceUnderTest, editions: str) -> None:
    ingestion_service.configure(
        editions=[(int(competition), int(season)) for competition, season in EDITION.findall(editions)]
    )


@given(
    parsers.parse(
        'the Open Data at commit "{commit}" lists the Matches {matches} '
        "for competition {competition:d} season {season:d}"
    )
)
def open_data_lists_matches(
    ingestion_service: ServiceUnderTest, commit: str, matches: str, competition: int, season: int
) -> None:
    ingestion_service.open_data.put_matches(commit, competition, season, _matches(matches))


@given(parsers.parse('the Open Data at commit "{commit}" serves the files of the Matches {matches}'))
def open_data_serves_files(ingestion_service: ServiceUnderTest, commit: str, matches: str) -> None:
    for match in _matches(matches):
        ingestion_service.open_data.put_match(commit, match)


@given(parsers.parse('the Open Data at commit "{commit}" serves events of the Match {match:d} without an index'))
def open_data_serves_events_without_index(ingestion_service: ServiceUnderTest, commit: str, match: int) -> None:
    ingestion_service.open_data.put_match_file(commit, "events", match, EVENTS_WITHOUT_INDEX)


@given(parsers.parse('the service reads the Open Data at commit "{commit}"'))
def service_reads_commit(ingestion_service: ServiceUnderTest, commit: str) -> None:
    ingestion_service.configure(commit=commit)


@given(parsers.parse("the maintainer planned competition {competition:d} season {season:d}"))
def maintainer_planned(ingestion_service: ServiceUnderTest, competition: int, season: int) -> None:
    response = ingestion_service.management().post("/plans", params={"competition": competition, "season": season})
    assert response.status_code == 202


@when("the workers ingest the batches due")
def workers_ingest(ingestion_service: ServiceUnderTest) -> None:
    ingestion_service.work()


@then(parsers.parse("the batch of the Match {match:d} is INGESTED"))
def batch_ingested(ingestion_service: ServiceUnderTest, match: int) -> None:
    batch = _batch_of(ingestion_service, match)
    assert (batch["state"], batch.get("reason")) == ("INGESTED", None)


@then(parsers.parse('the batch of the Match {match:d} is REJECTED for its {kind} file at "{error}"'))
def batch_rejected(ingestion_service: ServiceUnderTest, match: int, kind: str, error: str) -> None:
    batch = _batch_of(ingestion_service, match)
    assert batch["state"] == "REJECTED"
    assert batch["reason"] == f"The {kind} file of the Match {match} breaks its schema at {error}"


@then(parsers.parse("every Raw Record of the Match {match:d} passed its schema"))
def raw_records_passed(ingestion_service: ServiceUnderTest, match: int) -> None:
    records = _raw_records_of(ingestion_service, match)
    assert sorted(str(record["kind"]) for record in records) == ["events", "lineups", "three-sixty"]
    assert [record["latest"]["validation"] for record in records] == [{"passed": True}] * 3


@then(parsers.parse('the events of the Match {match:d} are kept as they came, with the validation failed at "{error}"'))
def events_kept_failed(ingestion_service: ServiceUnderTest, match: int, error: str) -> None:
    [record] = _raw_records_of(ingestion_service, match, "events")
    latest = record["latest"]
    assert latest["validation"] == {"passed": False, "error": error}
    content = ingestion_service.api().get(f"/raw-records/{record['id']}/versions/{latest['version']}/content")
    assert (content.status_code, content.content) == (200, EVENTS_WITHOUT_INDEX)
