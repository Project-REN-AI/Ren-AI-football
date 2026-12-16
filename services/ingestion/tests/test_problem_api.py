# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from pathlib import Path
from typing import Annotated, Any, Literal

import httpx2
import pytest
import yaml
from fastapi import Depends, Header, Query
from fastapi.testclient import TestClient
from jsonschema import Draft202012Validator
from pydantic import BaseModel, Field
from starlette.exceptions import HTTPException
from support.app import ingestion_app

from ingestion.domain.error import DomainError, ProblemCode

REPOSITORY_ROOT = Path(__file__).resolve().parents[3]
PROBLEM_CONTRACT = REPOSITORY_ROOT / "contracts" / "problem"
PROBLEM_SCHEMA = Draft202012Validator(json.loads((PROBLEM_CONTRACT / "schema.json").read_text()))
REGISTERED_PROBLEMS = {
    entry["code"]: entry for entry in yaml.safe_load((PROBLEM_CONTRACT / "codes.yaml").read_text())["codes"]
}
TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"

TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
TRACEPARENT = f"00-{TRACE_ID}-00f067aa0ba902b7-01"
LEAKED_CAUSE = "db-internal:5432 refused SELECT name FROM ingestion_batches"


class LeakyFailureError(RuntimeError):
    pass


class UnmappedDomainError(DomainError):
    def __init__(self) -> None:
        super().__init__(ProblemCode("example.never-mapped"), "this rule has no problem mapping")


def fail_unexpectedly() -> None:
    raise LeakyFailureError(LEAKED_CAUSE)


def fail_with_unmapped_domain_error() -> None:
    raise UnmappedDomainError


class Tag(BaseModel):
    label: str


class Profile(BaseModel):
    nickname: str
    tags: list[Tag]
    ratio: Annotated[float, Field(alias="goals/shots~ratio")]


class Penalty(BaseModel):
    kind: Literal["penalty"]
    minute: int


class FreeKick(BaseModel):
    kind: Literal["free-kick"]
    distance: int


class SetPiece(BaseModel):
    piece: Annotated[Penalty | FreeKick, Field(discriminator="kind")]
    shirt: int | bool
    scores: dict[int, str]


class GoalScorer(BaseModel):
    scorer: str


class Goal(BaseModel):
    type: Literal["goal"]
    goal: GoalScorer
    minute: int


class Card(BaseModel):
    type: Literal["card"]
    minute: int


class MatchEvent(BaseModel):
    event: Annotated[Goal | Card, Field(discriminator="type")]


def create_match_event(match_event: MatchEvent) -> MatchEvent:
    return match_event


def create_profile(profile: Profile) -> Profile:
    return profile


def read_round(number: int) -> int:
    return number


def read_page(x_page_size: Annotated[int, Header()]) -> int:
    return x_page_size


def create_set_piece(set_piece: SetPiece) -> SetPiece:
    return set_piece


def read_matches(ids: Annotated[list[int], Query()]) -> list[int]:
    return ids


def page_limit(limit: int) -> int:
    return limit


def read_limited(limit: int, checked_limit: Annotated[int, Depends(page_limit)]) -> int:
    return limit + checked_limit


@pytest.fixture
def validating_client() -> TestClient:
    app = ingestion_app()
    app.post("/validations/profiles")(create_profile)
    app.get("/validations/rounds/{number}")(read_round)
    app.get("/validations/pages")(read_page)
    app.get("/validations/limited")(read_limited)
    app.post("/validations/set-pieces")(create_set_piece)
    app.get("/validations/matches")(read_matches)
    app.post("/validations/match-events")(create_match_event)
    return TestClient(app)


def fail_with_unmapped_http_status() -> None:
    raise HTTPException(status_code=418, detail="teapot-internal detail")


@pytest.fixture
def failing_client() -> TestClient:
    app = ingestion_app()
    app.get("/failures/unexpected")(fail_unexpectedly)
    app.get("/failures/unmapped-domain-error")(fail_with_unmapped_domain_error)
    app.get("/failures/unmapped-http-status")(fail_with_unmapped_http_status)
    return TestClient(app)


def log_lines(capsys: pytest.CaptureFixture[str]) -> list[dict[str, Any]]:
    return [json.loads(line) for line in capsys.readouterr().out.splitlines()]


def assert_is_registered_problem(response: httpx2.Response, code: str, instance: str) -> dict[str, Any]:
    problem: dict[str, Any] = response.json()
    assert response.headers["content-type"] == "application/problem+json"
    assert list(PROBLEM_SCHEMA.iter_errors(problem)) == []
    registered = REGISTERED_PROBLEMS[code]
    assert problem["code"] == code
    assert problem["status"] == response.status_code == registered["status"]
    assert problem["title"] == registered["title"]
    assert problem["type"] == f"{TYPE_BASE}{code}.md"
    assert (REPOSITORY_ROOT / "docs" / "problems" / f"{code}.md").is_file()
    assert problem["traceId"] == TRACE_ID
    assert problem["instance"] == instance
    return problem


def test_unknown_batch_is_the_batch_not_found_problem(client: TestClient, capsys: pytest.CaptureFixture[str]) -> None:
    batch_id = "6f0c3b8a-2d4e-4f1a-9b7c-5e8d0a1f2b3c"

    response = client.get(f"/batches/{batch_id}", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "ingestion.batch-not-found", f"/batches/{batch_id}")
    assert problem["detail"] == f"No Ingestion Batch has the id {batch_id}."
    lines = log_lines(capsys)
    assert [line for line in lines if line["level"] == "ERROR"] == []
    [access_line] = [line for line in lines if line["message"] == "request completed"]
    assert access_line["trace_id"] == TRACE_ID
    assert access_line["http.response.status_code"] == 404


def test_unexpected_failure_is_an_internal_error_that_leaks_nothing(
    failing_client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    response = failing_client.get("/failures/unexpected?token=abc", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.internal-error", "/failures/unexpected")
    assert LEAKED_CAUSE not in response.text
    assert "db-internal" not in response.text
    assert LeakyFailureError.__name__ not in response.text
    assert "Traceback" not in response.text
    assert "token" not in problem["instance"]
    [error_line] = [line for line in log_lines(capsys) if line["level"] == "ERROR"]
    assert error_line["trace_id"] == TRACE_ID
    assert error_line["exception.type"] == LeakyFailureError.__name__
    assert error_line["exception.message"] == LEAKED_CAUSE
    assert "fail_unexpectedly" in error_line["exception.stacktrace"]


def test_domain_error_without_mapping_is_an_internal_error_logged_with_its_code(
    failing_client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    response = failing_client.get("/failures/unmapped-domain-error", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.internal-error", "/failures/unmapped-domain-error")
    assert "never-mapped" not in response.text
    assert problem["detail"] != "this rule has no problem mapping"
    [error_line] = [line for line in log_lines(capsys) if line["level"] == "ERROR"]
    assert error_line["trace_id"] == TRACE_ID
    assert error_line["problem.code"] == "example.never-mapped"


def test_limit_out_of_range_is_an_invalid_request_naming_the_parameter(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    response = client.get("/batches?limit=0", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/batches")
    assert problem["errors"] == [{"parameter": "limit", "detail": "Input should be greater than or equal to 1"}]
    lines = log_lines(capsys)
    assert [line for line in lines if line["level"] == "ERROR"] == []
    [access_line] = [line for line in lines if line["message"] == "request completed"]
    assert access_line["trace_id"] == TRACE_ID
    assert access_line["http.response.status_code"] == 400


def test_invalid_body_fields_are_pointed_at_one_item_per_field(validating_client: TestClient) -> None:
    response = validating_client.post(
        "/validations/profiles?draft=1",
        json={"tags": [{"label": "ok"}, {"label": 7}], "goals/shots~ratio": "high"},
        headers={"traceparent": TRACEPARENT},
    )

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/profiles")
    assert problem["errors"] == [
        {"pointer": "/nickname", "detail": "Field required"},
        {"pointer": "/tags/1/label", "detail": "Input should be a valid string"},
        {
            "pointer": "/goals~1shots~0ratio",
            "detail": "Input should be a valid number, unable to parse string as a number",
        },
    ]


def test_malformed_body_points_at_the_whole_document(validating_client: TestClient) -> None:
    response = validating_client.post(
        "/validations/profiles",
        content=b'{"nickname": ',
        headers={"traceparent": TRACEPARENT, "content-type": "application/json"},
    )

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/profiles")
    [error] = problem["errors"]
    assert error["pointer"] == ""


def test_missing_body_points_at_the_whole_document(validating_client: TestClient) -> None:
    response = validating_client.post("/validations/profiles", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/profiles")
    assert problem["errors"] == [{"pointer": "", "detail": "Field required"}]


def test_invalid_path_parameter_is_named(validating_client: TestClient) -> None:
    response = validating_client.get("/validations/rounds/first", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/rounds/first")
    assert problem["errors"] == [
        {"parameter": "number", "detail": "Input should be a valid integer, unable to parse string as an integer"}
    ]


def test_invalid_header_is_named_as_sent(validating_client: TestClient) -> None:
    response = validating_client.get("/validations/pages", headers={"traceparent": TRACEPARENT, "x-page-size": "many"})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/pages")
    assert problem["errors"] == [
        {"parameter": "x-page-size", "detail": "Input should be a valid integer, unable to parse string as an integer"}
    ]


def test_parameter_required_twice_is_one_item(validating_client: TestClient) -> None:
    response = validating_client.get("/validations/limited", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/limited")
    assert problem["errors"] == [{"parameter": "limit", "detail": "Field required"}]


def test_union_and_mapping_errors_point_at_members_of_the_body(validating_client: TestClient) -> None:
    response = validating_client.post(
        "/validations/set-pieces",
        json={"piece": {"kind": "free-kick"}, "shirt": "ten", "scores": {"first": "win"}},
        headers={"traceparent": TRACEPARENT},
    )

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/set-pieces")
    assert [error["pointer"] for error in problem["errors"]] == ["/piece/distance", "/shirt", "/scores/first"]


def test_invalid_items_of_a_list_parameter_are_one_item_naming_it(validating_client: TestClient) -> None:
    response = validating_client.get("/validations/matches?ids=1&ids=a&ids=b", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/matches")
    assert problem["errors"] == [
        {"parameter": "ids", "detail": "Input should be a valid integer, unable to parse string as an integer"}
    ]


def test_openapi_documents_invalid_request_instead_of_422(client: TestClient) -> None:
    batches = client.get("/openapi.json").json()["paths"]["/batches"]["get"]

    assert "422" not in batches["responses"]
    assert batches["responses"]["400"]["content"] == {"application/problem+json": {}}


@pytest.mark.parametrize(
    ("event", "pointers"),
    [
        ({"type": "goal", "goal": {"scorer": "Ren Football"}, "minute": "late"}, ["/event/minute"]),
        ({"type": "goal", "goal": "Ren Football", "minute": "late"}, ["/event/goal", "/event/minute"]),
        ({"type": "goal", "goal": {"scorer": "Ren Football"}}, ["/event/minute"]),
    ],
)
def test_union_tag_named_like_a_member_is_not_part_of_the_pointer(
    validating_client: TestClient, event: dict[str, Any], pointers: list[str]
) -> None:
    response = validating_client.post(
        "/validations/match-events", json={"event": event}, headers={"traceparent": TRACEPARENT}
    )

    problem = assert_is_registered_problem(response, "common.invalid-request", "/validations/match-events")
    assert [error["pointer"] for error in problem["errors"]] == pointers


def test_unknown_route_is_the_not_found_problem(client: TestClient, capsys: pytest.CaptureFixture[str]) -> None:
    response = client.get("/nowhere?token=abc", headers={"traceparent": TRACEPARENT})

    assert_is_registered_problem(response, "common.not-found", "/nowhere")
    assert "token" not in response.text
    [access_line] = [line for line in log_lines(capsys) if line["message"] == "request completed"]
    assert access_line["trace_id"] == TRACE_ID
    assert access_line["http.response.status_code"] == 404


def test_method_the_route_does_not_accept_is_the_method_not_allowed_problem(
    client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    response = client.delete("/batches", headers={"traceparent": TRACEPARENT})

    assert_is_registered_problem(response, "common.method-not-allowed", "/batches")
    assert response.headers["allow"] == "GET"
    [access_line] = [line for line in log_lines(capsys) if line["message"] == "request completed"]
    assert access_line["trace_id"] == TRACE_ID
    assert access_line["http.response.status_code"] == 405


def test_http_status_without_mapping_is_an_internal_error(
    failing_client: TestClient, capsys: pytest.CaptureFixture[str]
) -> None:
    response = failing_client.get("/failures/unmapped-http-status", headers={"traceparent": TRACEPARENT})

    assert_is_registered_problem(response, "common.internal-error", "/failures/unmapped-http-status")
    assert "teapot-internal" not in response.text
    [error_line] = [line for line in log_lines(capsys) if line["level"] == "ERROR"]
    assert error_line["trace_id"] == TRACE_ID
    assert error_line["http.response.status_code"] == 418
