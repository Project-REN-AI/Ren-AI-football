# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, status
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from pydantic import BaseModel

from python_example.api.access_log import AccessLogMiddleware
from python_example.domain.greeting import BlankNameError, greet
from python_example.telemetry import configure_telemetry


class GreetingResponse(BaseModel):
    message: str


def create_app() -> FastAPI:
    """Compose the HTTP application with its telemetry, configured from the ``OTEL_*`` variables."""
    telemetry = configure_telemetry()

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        yield
        telemetry.shutdown()

    app = FastAPI(title=telemetry.service_name, lifespan=lifespan)
    app.add_middleware(AccessLogMiddleware)
    app.get("/greetings/{name}")(read_greeting)
    FastAPIInstrumentor.instrument_app(app, tracer_provider=telemetry.tracer_provider)
    return app


def read_greeting(name: str) -> GreetingResponse:
    try:
        return GreetingResponse(message=greet(name))
    except BlankNameError as error:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(error)) from error
