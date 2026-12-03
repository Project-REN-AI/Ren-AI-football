# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import logging
from dataclasses import dataclass
from urllib.parse import quote

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from opentelemetry import trace

from python_example.domain.error import DomainError, ProblemCode

PROBLEM_TYPE_BASE = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
PROBLEM_MEDIA_TYPE = "application/problem+json"
INTERNAL_ERROR = ProblemCode("common.internal-error")

_INTERNAL_ERROR_DETAIL = "The server failed to complete the request."
_logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class _RegisteredProblem:
    status: int
    title: str


_REGISTERED_PROBLEMS = {
    INTERNAL_ERROR: _RegisteredProblem(500, "Internal Error"),
    ProblemCode("example.blank-name"): _RegisteredProblem(422, "Blank Name"),
}


def install_problem_handlers(app: FastAPI) -> None:
    """Make every error response of ``app`` a Problem: a DomainError with a mapping becomes its registered Problem,
    and anything else becomes ``common.internal-error``, logged with its cause and never exposed to the client."""
    app.exception_handler(DomainError)(_domain_error_to_problem)
    app.exception_handler(Exception)(_unexpected_error_to_problem)


def problem_response(request: Request, code: ProblemCode, detail: str) -> JSONResponse:
    """Build the ``application/problem+json`` response of a ProblemCode registered in this mapper.

    ``type`` derives from ``code``, ``traceId`` is the trace of the active span and ``instance`` is the request path
    without query string.
    """
    registered = _REGISTERED_PROBLEMS[code]
    return JSONResponse(
        {
            "type": f"{PROBLEM_TYPE_BASE}{code}.md",
            "title": registered.title,
            "status": registered.status,
            "detail": detail,
            "code": code,
            "traceId": trace.format_trace_id(trace.get_current_span().get_span_context().trace_id),
            "instance": quote(request.url.path),
        },
        status_code=registered.status,
        media_type=PROBLEM_MEDIA_TYPE,
    )


async def _domain_error_to_problem(request: Request, error: DomainError) -> JSONResponse:
    if error.code not in _REGISTERED_PROBLEMS:
        _logger.error("domain error without problem mapping", exc_info=error, extra={"problem.code": error.code})
        return problem_response(request, INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)
    return problem_response(request, error.code, error.detail)


async def _unexpected_error_to_problem(request: Request, error: Exception) -> JSONResponse:
    _logger.error("unhandled exception", exc_info=error)
    return problem_response(request, INTERNAL_ERROR, _INTERNAL_ERROR_DETAIL)
