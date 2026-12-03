# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from pathlib import Path
from typing import Any

import httpx2
import pytest
import yaml
from fastapi.testclient import TestClient
from jsonschema import Draft202012Validator
from starlette.exceptions import HTTPException

from python_example.api.app import create_app
from python_example.domain.error import DomainError, ProblemCode

REPOSITORY_ROOT = Path(__file__).resolve().parents[3]
PROBLEM_CONTRACT = REPOSITORY_ROOT / "contracts" / "problem"
PROBLEM_SCHEMA = Draft202012Validator(json.loads((PROBLEM_CONTRACT / "schema.json").read_text()))
REGISTERED_PROBLEMS = {
    entry["code"]: entry for entry in yaml.safe_load((PROBLEM_CONTRACT / "codes.yaml").read_text())["codes"]
}
TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"

TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
TRACEPARENT = f"00-{TRACE_ID}-00f067aa0ba902b7-01"
LEAKED_CAUSE = "db-internal:5432 refused SELECT name FROM greetings"


class LeakyFailureError(RuntimeError):
    pass


class UnmappedDomainError(DomainError):
    def __init__(self) -> None:
        super().__init__(ProblemCode("example.never-mapped"), "this rule has no problem mapping")


def fail_unexpectedly() -> None:
    raise LeakyFailureError(LEAKED_CAUSE)


def fail_with_unmapped_domain_error() -> None:
    raise UnmappedDomainError


def fail_with_unmapped_http_status() -> None:
    raise HTTPException(status_code=418, detail="teapot-internal detail")


@pytest.fixture
def failing_client() -> TestClient:
    app = create_app()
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


def test_blank_name_is_the_blank_name_problem(client: TestClient, capsys: pytest.CaptureFixture[str]) -> None:
    response = client.get("/greetings?name=%20%20", headers={"traceparent": TRACEPARENT})

    problem = assert_is_registered_problem(response, "example.blank-name", "/greetings")
    assert problem["detail"] == "name must not be blank"
    lines = log_lines(capsys)
    assert [line for line in lines if line["level"] == "ERROR"] == []
    [access_line] = [line for line in lines if line["message"] == "request completed"]
    assert access_line["trace_id"] == TRACE_ID
    assert access_line["http.response.status_code"] == 422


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
    response = client.delete("/greetings?name=Ada", headers={"traceparent": TRACEPARENT})

    assert_is_registered_problem(response, "common.method-not-allowed", "/greetings")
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
