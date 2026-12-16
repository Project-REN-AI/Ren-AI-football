# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from fastapi import FastAPI

from ingestion.api.app import ReadinessCheck, create_app
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.telemetry import Telemetry, configure_telemetry
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue


def ingestion_app(
    telemetry: Telemetry | None = None,
    batches: IngestionBatchQueue | None = None,
    readiness_checks: Sequence[ReadinessCheck] = (),
) -> FastAPI:
    """The application over ``batches``, an empty FakeIngestionBatchQueue when left out, exporting through
    ``telemetry``, one configured from the ``OTEL_*`` variables when left out."""
    return create_app(
        configure_telemetry() if telemetry is None else telemetry,
        FakeIngestionBatchQueue() if batches is None else batches,
        readiness_checks,
    )
