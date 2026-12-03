# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import re
from collections.abc import AsyncIterator, Iterable
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, Response, status
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from pydantic import BaseModel

from python_example.api.access_log import AccessLogMiddleware
from python_example.domain.greeting import BlankNameError, greet
from python_example.telemetry import Telemetry, configure_telemetry

LIVENESS_PATH = "/livez"
READINESS_PATH = "/readyz"
HEALTH_PATHS = frozenset({LIVENESS_PATH, READINESS_PATH})


class GreetingResponse(BaseModel):
    message: str


def create_app(telemetry: Telemetry | None = None) -> FastAPI:
    """Compose the HTTP application with the given telemetry, or one configured from the ``OTEL_*`` variables.

    ``/livez`` and ``/readyz`` stay out of the traces, the route metrics and the access log.
    """
    if telemetry is None:
        telemetry = configure_telemetry()

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        yield
        telemetry.shutdown()

    app = FastAPI(title=telemetry.service_name, lifespan=lifespan)
    app.add_middleware(AccessLogMiddleware, excluded_paths=HEALTH_PATHS)
    app.get(LIVENESS_PATH)(read_liveness)
    app.get(READINESS_PATH)(read_readiness)
    app.get("/greetings/{name}")(read_greeting)
    FastAPIInstrumentor.instrument_app(
        app,
        tracer_provider=telemetry.tracer_provider,
        excluded_urls=_url_patterns_matching_exactly(HEALTH_PATHS),
    )
    return app


def _url_patterns_matching_exactly(paths: Iterable[str]) -> str:
    return ",".join(f"^[^:/]+://[^/]+{re.escape(path)}$" for path in sorted(paths))


def read_liveness() -> Response:
    return Response()


def read_readiness() -> Response:
    return Response()


def read_greeting(name: str) -> GreetingResponse:
    try:
        return GreetingResponse(message=greet(name))
    except BlankNameError as error:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(error)) from error
