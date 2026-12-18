# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterable
from enum import StrEnum

from opentelemetry.metrics import CallbackOptions, MeterProvider, Observation

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchQueue
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileMissingError, OpenDataSource

BATCHES = "ingestion.batch.count"
BATCH_DURATION = "ingestion.batch.duration"
OPEN_DATA_REQUESTS = "ingestion.open_data.requests"
OUTBOX_PENDING = "ingestion.outbox.pending"
BATCH_STATE = "ingestion.batch.state"
ERROR_TYPE = "error.type"
FILE_KIND = "open_data.file.kind"
OUTCOME = "ingestion.open_data.outcome"


class OpenDataOutcome(StrEnum):
    SERVED = "served"
    MISSING = "missing"
    UNAVAILABLE = "unavailable"


class IngestionMetrics:
    """The metrics of the ingestion on the ``ingestion`` meter of ``meter_provider``: ``ingestion.batch.count``, the
    Ingestion Batches of ``batches`` in each state, read at every collection; ``ingestion.batch.duration``, how long
    each batch a worker held took, by the state it was kept in or by the type of the error that failed it;
    ``ingestion.open_data.requests``, the reads of the Open Data by file kind and outcome; and
    ``ingestion.outbox.pending``, the events of the outbox of ``batches`` not published yet, read at every
    collection."""

    def __init__(self, meter_provider: MeterProvider, batches: IngestionBatchQueue) -> None:
        meter = meter_provider.get_meter("ingestion")
        self._batches = batches
        meter.create_observable_gauge(
            BATCHES,
            callbacks=[self._observe_batches],
            unit="{batch}",
            description="Ingestion Batches in each state.",
        )
        meter.create_observable_gauge(
            OUTBOX_PENDING,
            callbacks=[self._observe_outbox],
            unit="{event}",
            description="Events of the outbox not published yet.",
        )
        self._duration = meter.create_histogram(
            BATCH_DURATION, unit="s", description="Time a worker took on an Ingestion Batch."
        )
        self._requests = meter.create_counter(
            OPEN_DATA_REQUESTS, unit="{request}", description="Reads of the StatsBomb Open Data."
        )

    def batch_worked(self, seconds: float, batch: IngestionBatch) -> None:
        self._duration.record(seconds, {BATCH_STATE: batch.state.value})

    def batch_failed(self, seconds: float, error: BaseException) -> None:
        self._duration.record(seconds, {ERROR_TYPE: type(error).__name__})

    def open_data_read(self, file: OpenDataFile, outcome: OpenDataOutcome) -> None:
        self._requests.add(1, {FILE_KIND: file.kind.value, OUTCOME: outcome.value})

    def _observe_batches(self, _options: CallbackOptions) -> Iterable[Observation]:
        return [
            Observation(self._batches.list(IngestionBatchFilter(state=state), 0, 0).total, {BATCH_STATE: state.value})
            for state in IngestionBatchState
        ]

    def _observe_outbox(self, _options: CallbackOptions) -> Iterable[Observation]:
        return [Observation(self._batches.pending_events())]


class MeteredOpenDataSource:
    """OpenDataSource that reads from ``source`` and counts each read in ``metrics`` by its outcome: served, missing
    or, on any other error, unavailable. Every error goes through."""

    def __init__(self, source: OpenDataSource, metrics: IngestionMetrics) -> None:
        self._source = source
        self._metrics = metrics

    def read(self, commit: str, file: OpenDataFile) -> bytes:
        try:
            content = self._source.read(commit, file)
        except OpenDataFileMissingError:
            self._metrics.open_data_read(file, OpenDataOutcome.MISSING)
            raise
        except Exception:
            self._metrics.open_data_read(file, OpenDataOutcome.UNAVAILABLE)
            raise
        self._metrics.open_data_read(file, OpenDataOutcome.SERVED)
        return content
