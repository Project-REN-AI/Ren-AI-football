# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from fastapi import FastAPI

from ingestion.api.app import ReadinessCheck, create_app, create_management_app
from ingestion.domain.edition import Edition
from ingestion.domain.edition_planning import EditionPlanning
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.telemetry import Telemetry, configure_telemetry
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.ingestion_batches import COMMIT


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


def ingestion_management_app(
    open_data: FakeOpenDataSource,
    batches: IngestionBatchQueue,
    *,
    commit: str = COMMIT,
    editions: Sequence[Edition] = (),
    telemetry: Telemetry | None = None,
) -> FastAPI:
    """The management application planning the ``editions`` at the Open Data ``commit`` read from ``open_data`` into
    ``batches``, exporting through ``telemetry``, one configured from the ``OTEL_*`` variables when left out."""
    return create_management_app(
        configure_telemetry() if telemetry is None else telemetry,
        EditionPlanning(commit, editions, open_data, batches),
    )
