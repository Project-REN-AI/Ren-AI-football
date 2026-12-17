# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import Sequence
from typing import Protocol

import httpx2
from fastapi.testclient import TestClient
from pytest_bdd import given, parsers, scenarios, then, when

scenarios("edition_planning.feature")

EDITION = re.compile(r"competition (\d+) season (\d+)")


class OpenDataUnderTest(Protocol):
    def put_matches(self, commit: str, competition: int, season: int, matches: Sequence[int]) -> None:
        """Serve, at ``commit``, the matches file of the edition listing ``matches``."""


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


def _matches(listed: str) -> list[int]:
    return [int(match) for match in re.split(r", | and ", listed)]


def _plan(ingestion_service: ServiceUnderTest, competition: int | None, season: int | None) -> httpx2.Response:
    params = {} if competition is None else {"competition": competition, "season": season}
    return ingestion_service.management().post("/plans", params=params)


def _batches(ingestion_service: ServiceUnderTest) -> list[dict[str, object]]:
    response = ingestion_service.api().get("/batches", params={"limit": 200})
    assert response.status_code == 200
    items: list[dict[str, object]] = response.json()["items"]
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


@given(parsers.parse('the service reads the Open Data at commit "{commit}"'))
def service_reads_commit(ingestion_service: ServiceUnderTest, commit: str) -> None:
    ingestion_service.configure(commit=commit)


@given(parsers.parse("the maintainer planned competition {competition:d} season {season:d}"))
def maintainer_planned(ingestion_service: ServiceUnderTest, competition: int, season: int) -> None:
    assert _plan(ingestion_service, competition, season).status_code == 202


@when(
    parsers.parse("the maintainer plans competition {competition:d} season {season:d}"),
    target_fixture="planning",
)
def maintainer_plans_edition(ingestion_service: ServiceUnderTest, competition: int, season: int) -> httpx2.Response:
    return _plan(ingestion_service, competition, season)


@when("the maintainer plans every edition", target_fixture="planning")
def maintainer_plans_every_edition(ingestion_service: ServiceUnderTest) -> httpx2.Response:
    return _plan(ingestion_service, None, None)


@then(parsers.parse("the planning answers 202 with {created:d} batches created and {existing:d} already existing"))
def planning_answers_counts(planning: httpx2.Response, created: int, existing: int) -> None:
    assert planning.status_code == 202
    assert (planning.json()["created"], planning.json()["existing"]) == (created, existing)


@then(parsers.parse('the planning answers {status:d} with the Problem "{code}"'))
def planning_answers_problem(planning: httpx2.Response, status: int, code: str) -> None:
    assert planning.status_code == status
    assert planning.headers["content-type"] == "application/problem+json"
    assert planning.json()["code"] == code


@then(parsers.parse('the batches at commit "{commit}" are the pending Matches {matches}'))
def batches_at_commit(ingestion_service: ServiceUnderTest, commit: str, matches: str) -> None:
    at_commit = [batch for batch in _batches(ingestion_service) if batch["commit"] == commit]
    assert [(batch["match"], batch["state"], batch["attempts"]) for batch in at_commit] == [
        (match, "PENDING", 0) for match in sorted(_matches(matches))
    ]


@then(parsers.parse("the service holds {count:d} batches"))
def service_holds(ingestion_service: ServiceUnderTest, count: int) -> None:
    assert len(_batches(ingestion_service)) == count
