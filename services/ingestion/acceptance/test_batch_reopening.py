# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import Sequence
from typing import Any, Protocol

from fastapi.testclient import TestClient
from httpx2 import Response
from pytest_bdd import given, parsers, scenarios, then, when

scenarios("batch_reopening.feature")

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


def _batch_of(ingestion_service: ServiceUnderTest, match: int) -> dict[str, Any]:
    response = ingestion_service.api().get("/batches", params={"limit": 200})
    assert response.status_code == 200
    [batch] = [batch for batch in response.json()["items"] if batch["match"] == match]
    return dict(batch)


def _reopen(ingestion_service: ServiceUnderTest, match: int) -> Response:
    batch_id = _batch_of(ingestion_service, match)["id"]
    return ingestion_service.management().post(f"/batches/{batch_id}/reopening")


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


@given(parsers.parse('the Open Data at commit "{commit}" serves events of the Matches {matches} without an index'))
def open_data_serves_events_without_index(ingestion_service: ServiceUnderTest, commit: str, matches: str) -> None:
    for match in _matches(matches):
        ingestion_service.open_data.put_match_file(commit, "events", match, EVENTS_WITHOUT_INDEX)


@given(parsers.parse('the service reads the Open Data at commit "{commit}"'))
def service_reads_commit(ingestion_service: ServiceUnderTest, commit: str) -> None:
    ingestion_service.configure(commit=commit)


@given(parsers.parse("the maintainer planned competition {competition:d} season {season:d}"))
def maintainer_planned(ingestion_service: ServiceUnderTest, competition: int, season: int) -> None:
    response = ingestion_service.management().post("/plans", params={"competition": competition, "season": season})
    assert response.status_code == 202


@given("the workers ingested the batches due")
@when("the workers ingest the batches due")
def workers_ingest(ingestion_service: ServiceUnderTest) -> None:
    ingestion_service.work()


@given(parsers.parse("the batch of the Match {match:d} FAILED with a reason after {attempts:d} attempt"))
def batch_failed(ingestion_service: ServiceUnderTest, match: int, attempts: int) -> None:
    batch = _batch_of(ingestion_service, match)
    assert (batch["state"], batch["attempts"]) == ("FAILED", attempts)
    assert batch.get("reason")
    assert "nextAttemptAt" not in batch


@given(parsers.parse("the maintainer reopened the batch of the Match {match:d}"))
def maintainer_reopened(ingestion_service: ServiceUnderTest, match: int) -> None:
    assert _reopen(ingestion_service, match).status_code == 200


@when(parsers.parse("the maintainer reopens the batch of the Match {match:d}"), target_fixture="reopening")
def maintainer_reopens(ingestion_service: ServiceUnderTest, match: int) -> Response:
    return _reopen(ingestion_service, match)


@when(parsers.parse("the maintainer reopens every {state} batch"), target_fixture="reopening")
def maintainer_reopens_every(ingestion_service: ServiceUnderTest, state: str) -> Response:
    return ingestion_service.management().post("/reopenings", params={"state": state})


@then(parsers.parse("the reopening answers 200 with the batch of the Match {match:d} PENDING"))
def reopening_answers_batch(reopening: Response, match: int) -> None:
    assert reopening.status_code == 200
    assert (reopening.json()["match"], reopening.json()["state"]) == (match, "PENDING")


@then(parsers.parse("the reopening answers 200 with {reopened:d} {state} batches reopened"))
def reopening_answers_count(reopening: Response, reopened: int, state: str) -> None:
    assert reopening.status_code == 200
    assert reopening.json() == {"state": state, "reopened": reopened}


@then(parsers.parse("the reopening answers 409 {code}"))
def reopening_refused(reopening: Response, code: str) -> None:
    assert reopening.status_code == 409
    assert reopening.headers["content-type"] == "application/problem+json"
    assert reopening.json()["code"] == code


@then(parsers.parse("the batches of the Matches {matches} are PENDING without attempts, reason or next attempt"))
def batches_pending_afresh(ingestion_service: ServiceUnderTest, matches: str) -> None:
    for match in _matches(matches):
        batch = _batch_of(ingestion_service, match)
        assert (batch["state"], batch["attempts"]) == ("PENDING", 0)
        assert "reason" not in batch
        assert "nextAttemptAt" not in batch


@then(parsers.parse("the batch of the Match {match:d} is INGESTED"))
def batch_ingested(ingestion_service: ServiceUnderTest, match: int) -> None:
    batch = _batch_of(ingestion_service, match)
    assert (batch["state"], batch.get("reason")) == ("INGESTED", None)
