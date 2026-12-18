# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import os
import re
from collections.abc import AsyncIterator, Iterable, Sequence
from contextlib import asynccontextmanager
from typing import Protocol

from fastapi import FastAPI, Response
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor

from ingestion.api.access_log import AccessLogMiddleware
from ingestion.api.batches import batches_router
from ingestion.api.plans import plans_router
from ingestion.api.problem import DependencyUnavailableError, document_problems, install_problem_handlers
from ingestion.api.raw_records import raw_records_router
from ingestion.api.reopenings import reopenings_router
from ingestion.domain.edition_planning import EditionPlanning
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordStore
from ingestion.telemetry import Telemetry

LIVENESS_PATH = "/livez"
READINESS_PATH = "/readyz"
HEALTH_PATHS = frozenset({LIVENESS_PATH, READINESS_PATH})


class ReadinessCheck(Protocol):
    def ready(self) -> bool:
        """Whether the dependency answers now."""


class CheckedIngestionBatchQueue(IngestionBatchQueue, ReadinessCheck, Protocol):
    """An IngestionBatchQueue that says whether its database answers."""


class CheckedRawRecordStore(RawRecordStore, ReadinessCheck, Protocol):
    """A RawRecordStore that says whether its database answers."""


def create_app(
    telemetry: Telemetry,
    batches: CheckedIngestionBatchQueue,
    raw_records: CheckedRawRecordStore,
    keeping: RawRecordKeeping,
) -> FastAPI:
    """Compose the HTTP application over ``batches`` and ``raw_records``, reading the content of the Raw Records
    through ``keeping``, exporting through ``telemetry``.

    ``/livez`` always answers ``200``; ``/readyz`` answers ``200`` while ``batches`` and ``raw_records`` are ready
    and ``503`` otherwise, whatever the object store of ``keeping`` does. Both stay out of the traces, the route
    metrics and the access log.
    """
    readiness_checks: Sequence[ReadinessCheck] = (batches, raw_records)

    def read_readiness() -> Response:
        if not all(check.ready() for check in readiness_checks):
            raise DependencyUnavailableError("A dependency of the service does not answer.")
        return Response()

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        yield
        telemetry.shutdown()

    app = FastAPI(title=telemetry.service_name, lifespan=lifespan)
    app.get(LIVENESS_PATH)(read_liveness)
    app.get(READINESS_PATH)(read_readiness)
    app.include_router(batches_router(batches))
    app.include_router(raw_records_router(raw_records, keeping))
    return _instrumented(app, telemetry)


def create_management_app(telemetry: Telemetry, planning: EditionPlanning, batches: IngestionBatchQueue) -> FastAPI:
    """Compose the HTTP application of the management port, which plans the Ingestion Batches with ``planning`` and
    reopens those ``batches`` keeps, exporting through ``telemetry`` and leaving its shutdown to the application of
    ``create_app``."""
    app = FastAPI(title=f"{telemetry.service_name} management")
    app.include_router(plans_router(planning))
    app.include_router(reopenings_router(batches))
    return _instrumented(app, telemetry)


def _instrumented(app: FastAPI, telemetry: Telemetry) -> FastAPI:
    app.add_middleware(AccessLogMiddleware, excluded_paths=HEALTH_PATHS)
    install_problem_handlers(app)
    document_problems(app)
    FastAPIInstrumentor.instrument_app(
        app,
        tracer_provider=telemetry.tracer_provider,
        meter_provider=telemetry.meter_provider,
        excluded_urls=_excluded_urls(HEALTH_PATHS),
    )
    return app


def _excluded_urls(health_paths: Iterable[str]) -> str:
    # An explicit excluded_urls replaces the OTEL_* list instead of extending it:
    # https://github.com/open-telemetry/opentelemetry-python-contrib/blob/main/instrumentation/opentelemetry-instrumentation-fastapi/src/opentelemetry/instrumentation/fastapi/__init__.py
    from_environment = os.environ.get(
        "OTEL_PYTHON_FASTAPI_EXCLUDED_URLS", os.environ.get("OTEL_PYTHON_EXCLUDED_URLS", "")
    ).split(",")
    exact_health_paths = [f"^[^:/]+://[^/]+{re.escape(path)}$" for path in sorted(health_paths)]
    return ",".join(url for url in (*from_environment, *exact_health_paths) if url.strip())


def read_liveness() -> Response:
    return Response()
