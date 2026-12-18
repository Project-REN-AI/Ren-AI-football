# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
from collections.abc import Iterator, Mapping, Sequence
from dataclasses import dataclass
from typing import Literal
from urllib.parse import quote

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from opentelemetry import trace
from pydantic_core import ErrorDetails
from starlette import status
from starlette.exceptions import HTTPException
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from ingestion.domain.edition_planning import UNKNOWN_EDITION
from ingestion.domain.error import DomainError, ProblemCode
from ingestion.domain.ingestion_batch import BATCH_NOT_FOUND, BATCH_NOT_REOPENABLE
from ingestion.domain.raw_record import RAW_RECORD_NOT_FOUND

_PROBLEM_TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
_PROBLEM_MEDIA_TYPE = "application/problem+json"
_INTERNAL_ERROR = ProblemCode("common.internal-error")
_INTERNAL_ERROR_DETAIL = "The server failed to complete the request."
_INVALID_REQUEST = ProblemCode("common.invalid-request")
_INVALID_REQUEST_DETAIL = "The request has invalid fields."
_NOT_FOUND = ProblemCode("common.not-found")
_METHOD_NOT_ALLOWED = ProblemCode("common.method-not-allowed")
_DEPENDENCY_UNAVAILABLE = ProblemCode("common.dependency-unavailable")

_logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class _RegisteredProblem:
    status: int
    title: str


_REGISTERED_PROBLEMS = {
    _INTERNAL_ERROR: _RegisteredProblem(500, "Internal Error"),
    _INVALID_REQUEST: _RegisteredProblem(400, "Invalid Request"),
    _NOT_FOUND: _RegisteredProblem(404, "Not Found"),
    _METHOD_NOT_ALLOWED: _RegisteredProblem(405, "Method Not Allowed"),
    _DEPENDENCY_UNAVAILABLE: _RegisteredProblem(503, "Dependency Unavailable"),
    BATCH_NOT_FOUND: _RegisteredProblem(404, "Ingestion Batch Not Found"),
    BATCH_NOT_REOPENABLE: _RegisteredProblem(409, "Ingestion Batch Not Reopenable"),
    UNKNOWN_EDITION: _RegisteredProblem(422, "Unknown Edition"),
    RAW_RECORD_NOT_FOUND: _RegisteredProblem(404, "Raw Record Not Found"),
}


class DependencyUnavailableError(DomainError):
    """A dependency the service needs to answer does not answer now: ``common.dependency-unavailable``."""

    def __init__(self, detail: str) -> None:
        super().__init__(_DEPENDENCY_UNAVAILABLE, detail)


@dataclass(frozen=True)
class _HttpExceptionProblem:
    code: ProblemCode
    detail: str


_HTTP_EXCEPTION_PROBLEMS = {
    status.HTTP_404_NOT_FOUND: _HttpExceptionProblem(_NOT_FOUND, "No route matches the request path."),
    status.HTTP_405_METHOD_NOT_ALLOWED: _HttpExceptionProblem(
        _METHOD_NOT_ALLOWED, "The route does not accept the request method."
    ),
}


def install_problem_handlers(app: FastAPI) -> None:
    """Turn a DomainError or an HTTPException raised by ``app`` into its registered Problem, keeping the headers
    of the HTTPException, such as ``Allow``; a request that fails validation into ``common.invalid-request`` with
    one ``errors`` item per invalid field; any other exception, a DomainError or HTTP status without a mapping
    included, becomes ``common.internal-error``, logged once with its cause and never exposed.

    Install it after every other middleware, so that it runs outside them.
    """
    app.exception_handler(DomainError)(_domain_error_to_problem)
    app.exception_handler(RequestValidationError)(_validation_error_to_problem)
    app.exception_handler(HTTPException)(_http_exception_to_problem)
    app.add_middleware(_UnhandledErrorMiddleware)


def _problem_response(
    request: Request,
    code: ProblemCode,
    detail: str,
    *,
    errors: list[dict[str, str]] | None = None,
    headers: Mapping[str, str] | None = None,
) -> JSONResponse:
    registered = _REGISTERED_PROBLEMS[code]
    return JSONResponse(
        {
            "type": f"{_PROBLEM_TYPE_BASE}{code}.md",
            "title": registered.title,
            "status": registered.status,
            "detail": detail,
            "code": code,
            "traceId": trace.format_trace_id(trace.get_current_span().get_span_context().trace_id),
            "instance": quote(request.url.path),
            **({"errors": errors} if errors else {}),
        },
        status_code=registered.status,
        headers=headers,
        media_type=_PROBLEM_MEDIA_TYPE,
    )


async def _domain_error_to_problem(request: Request, error: DomainError) -> JSONResponse:
    if error.code not in _REGISTERED_PROBLEMS:
        _logger.error("domain error without problem mapping", exc_info=error, extra={"problem.code": error.code})
        return _problem_response(request, _INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)
    return _problem_response(request, error.code, error.detail)


async def _validation_error_to_problem(request: Request, error: RequestValidationError) -> JSONResponse:
    field_errors: dict[_InvalidField, str] = {}
    for item in error.errors():
        field_errors.setdefault(_invalid_field(item, error.body), item["msg"])
    return _problem_response(
        request,
        _INVALID_REQUEST,
        _INVALID_REQUEST_DETAIL,
        errors=[{field.kind: field.locator, "detail": detail} for field, detail in field_errors.items()],
    )


@dataclass(frozen=True)
class _InvalidField:
    kind: Literal["pointer", "parameter"]
    locator: str


def _invalid_field(item: ErrorDetails, body: object) -> _InvalidField:
    source, *location = item["loc"]
    if source != "body":
        return _InvalidField("parameter", str(location[0]))
    if item["type"] == "json_invalid":
        return _InvalidField("pointer", "")
    return _InvalidField("pointer", _body_pointer(location, body, item))


@dataclass(frozen=True)
class _BodyWalk:
    tokens: tuple[str | int, ...]
    reaches_last_token: bool = False
    lands_on_input: bool = False


def _body_pointer(location: Sequence[str | int], body: object, item: ErrorDetails) -> str:
    walk = max(
        _body_walks(location, body, item, _BodyWalk(())),
        key=lambda walk: (walk.lands_on_input, walk.reaches_last_token, len(walk.tokens)),
    )
    return "".join("/" + str(token).replace("~", "~0").replace("/", "~1") for token in walk.tokens)


def _body_walks(
    location: Sequence[str | int], value: object, item: ErrorDetails, consumed: _BodyWalk
) -> Iterator[_BodyWalk]:
    yield consumed
    for index, token in enumerate(location):
        member = _member(value, token)
        tokens = (*consumed.tokens, token)
        if index < len(location) - 1:
            if member is not _ABSENT:
                yield from _body_walks(location[index + 1 :], member, item, _BodyWalk(tokens))
        elif member is not _ABSENT:
            yield _BodyWalk(tokens, reaches_last_token=True, lands_on_input=member is item["input"])
        elif item["type"] == "missing" and isinstance(value, dict):
            yield _BodyWalk(tokens, reaches_last_token=True, lands_on_input=value is item["input"])


_ABSENT = object()


def _member(value: object, token: str | int) -> object:
    if isinstance(value, dict):
        return value.get(token, _ABSENT)
    if isinstance(value, list) and isinstance(token, int) and 0 <= token < len(value):
        return value[token]
    return _ABSENT


def document_problems(app: FastAPI) -> None:
    """Replace the ``422`` that FastAPI documents for request validation with the ``common.invalid-request`` ``400``.

    Call it after every route is registered: it generates and caches the OpenAPI document of ``app``.
    """
    document = app.openapi()
    for path_item in document.get("paths", {}).values():
        for operation in path_item.values():
            responses = operation.get("responses", {})
            if responses.pop("422", None) is not None:
                registered = _REGISTERED_PROBLEMS[_INVALID_REQUEST]
                responses["400"] = {"description": registered.title, "content": {_PROBLEM_MEDIA_TYPE: {}}}
    schemas = document.get("components", {}).get("schemas", {})
    schemas.pop("HTTPValidationError", None)
    schemas.pop("ValidationError", None)


async def _http_exception_to_problem(request: Request, error: HTTPException) -> JSONResponse:
    if error.status_code not in _HTTP_EXCEPTION_PROBLEMS:
        _logger.error(
            "http exception without problem mapping",
            exc_info=error,
            extra={"http.response.status_code": error.status_code},
        )
        return _problem_response(request, _INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)
    problem = _HTTP_EXCEPTION_PROBLEMS[error.status_code]
    return _problem_response(request, problem.code, problem.detail, headers=error.headers)


class _UnhandledErrorMiddleware:
    def __init__(self, app: ASGIApp) -> None:
        self._app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self._app(scope, receive, send)
            return
        response_started = False

        async def send_tracking_start(message: Message) -> None:
            nonlocal response_started
            response_started = response_started or message["type"] == "http.response.start"
            await send(message)

        try:
            await self._app(scope, receive, send_tracking_start)
        except Exception as error:
            _logger.error("unhandled exception", exc_info=error)
            if response_started:
                return
            await _problem_response(Request(scope), _INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)(scope, receive, send)
