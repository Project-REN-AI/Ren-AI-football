# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
from collections.abc import Mapping
from dataclasses import dataclass
from urllib.parse import quote

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from opentelemetry import trace
from starlette import status
from starlette.exceptions import HTTPException
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from python_example.domain.error import DomainError, ProblemCode
from python_example.domain.greeting import BLANK_NAME

_PROBLEM_TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
_PROBLEM_MEDIA_TYPE = "application/problem+json"
_INTERNAL_ERROR = ProblemCode("common.internal-error")
_INTERNAL_ERROR_DETAIL = "The server failed to complete the request."
_NOT_FOUND = ProblemCode("common.not-found")
_METHOD_NOT_ALLOWED = ProblemCode("common.method-not-allowed")

_logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class _RegisteredProblem:
    status: int
    title: str


_REGISTERED_PROBLEMS = {
    _INTERNAL_ERROR: _RegisteredProblem(500, "Internal Error"),
    _NOT_FOUND: _RegisteredProblem(404, "Not Found"),
    _METHOD_NOT_ALLOWED: _RegisteredProblem(405, "Method Not Allowed"),
    BLANK_NAME: _RegisteredProblem(422, "Blank Name"),
}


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
    of the HTTPException, such as ``Allow``; any other exception, a DomainError or HTTP status without a mapping
    included, becomes ``common.internal-error``, logged once with its cause and never exposed.

    Install it after every other middleware, so that it runs outside them.
    """
    app.exception_handler(DomainError)(_domain_error_to_problem)
    app.exception_handler(HTTPException)(_http_exception_to_problem)
    app.add_middleware(_UnhandledErrorMiddleware)


def _problem_response(
    request: Request, code: ProblemCode, detail: str, headers: Mapping[str, str] | None = None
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


async def _http_exception_to_problem(request: Request, error: HTTPException) -> JSONResponse:
    if error.status_code not in _HTTP_EXCEPTION_PROBLEMS:
        _logger.error(
            "http exception without problem mapping",
            exc_info=error,
            extra={"http.response.status_code": error.status_code},
        )
        return _problem_response(request, _INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)
    problem = _HTTP_EXCEPTION_PROBLEMS[error.status_code]
    return _problem_response(request, problem.code, problem.detail, error.headers)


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
