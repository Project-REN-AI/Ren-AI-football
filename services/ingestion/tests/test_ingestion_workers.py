# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import threading
from collections.abc import Iterator
from datetime import timedelta

import pytest
from opentelemetry.sdk.metrics.export import HistogramDataPoint, InMemoryMetricReader
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, ingestion_batch
from support.open_data_samples import SCHEMAS
from support.polling import eventually

from ingestion.adapters.clock import SystemClock
from ingestion.adapters.ingestion_metrics import IngestionMetrics
from ingestion.adapters.ingestion_workers import IngestionWorkers
from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter
from ingestion.telemetry import configure_telemetry

MATCHES = range(1, 9)
PAUSE = timedelta(milliseconds=10)
WITHIN = timedelta(seconds=5)


class Workers:
    """Two IngestionWorkers over Fakes holding a PENDING batch for each of ``MATCHES``, all served by the Open
    Data."""

    def __init__(self) -> None:
        self.batches = FakeIngestionBatchQueue([ingestion_batch(match) for match in MATCHES])
        self.open_data = FakeOpenDataSource()
        for match in MATCHES:
            self.open_data.put_match(COMMIT, match, three_sixty=match % 2 == 0)
        self.records = FakeRawRecordStore()
        self.reader = InMemoryMetricReader()
        self.metrics = IngestionMetrics(configure_telemetry([self.reader]).meter_provider, self.batches)
        self.objects = FakeRawObjectStore()
        self.keeping = RawRecordKeeping(self.objects, self.records, SCHEMAS)
        self.ingestion = BatchIngestion(self.batches, self.open_data, self.keeping, SystemClock())
        self.workers = IngestionWorkers(self.ingestion, 2, self.metrics, idle_pause=PAUSE)

    def in_state(self, state: IngestionBatchState) -> int:
        return self.batches.list(IngestionBatchFilter(state=state), 0, 0).total

    def failed_attempts(self) -> int:
        data = self.reader.get_metrics_data()
        return sum(
            point.count
            for resource_metrics in (data.resource_metrics if data else [])
            for scope_metrics in resource_metrics.scope_metrics
            for metric in scope_metrics.metrics
            if metric.name == "ingestion.batch.duration"
            for point in metric.data.data_points
            if isinstance(point, HistogramDataPoint) and (point.attributes or {}).get("error.type")
        )


@pytest.fixture
def workers() -> Iterator[Workers]:
    running = Workers()
    yield running
    running.workers.stop()


def worker_threads() -> list[threading.Thread]:
    return [thread for thread in threading.enumerate() if thread.name.startswith("ingestion-worker-")]


def test_the_workers_ingest_every_pending_batch(workers: Workers) -> None:
    workers.workers.start()

    eventually(lambda: workers.in_state(IngestionBatchState.INGESTED) == len(MATCHES), within=WITHIN, every=PAUSE)

    assert workers.records.list(RawRecordFilter(), 0, 0).total == 2 * len(MATCHES) + len(MATCHES) // 2 + 1


def test_the_workers_keep_going_while_the_object_store_is_unavailable(workers: Workers) -> None:
    workers.objects.available = False
    workers.workers.start()
    eventually(lambda: workers.failed_attempts() > 2 * len(MATCHES), within=WITHIN, every=PAUSE)
    pending_while_unavailable = workers.in_state(IngestionBatchState.PENDING)

    workers.objects.available = True

    eventually(lambda: workers.in_state(IngestionBatchState.INGESTED) == len(MATCHES), within=WITHIN, every=PAUSE)
    assert pending_while_unavailable == len(MATCHES)
    assert {batch.attempts for batch in workers.batches.list(IngestionBatchFilter(), 0, 50).items} == {0}


def test_the_workers_retry_each_batch_the_open_data_does_not_serve_until_it_fails(workers: Workers) -> None:
    workers.open_data.available = False
    ingestion = BatchIngestion(
        workers.batches, workers.open_data, workers.keeping, SystemClock(), first_retry_delay=timedelta(0)
    )
    retrying = IngestionWorkers(ingestion, 2, workers.metrics, idle_pause=PAUSE)
    retrying.start()
    try:
        eventually(lambda: workers.in_state(IngestionBatchState.FAILED) == len(MATCHES), within=WITHIN, every=PAUSE)
        alive = len(worker_threads())
    finally:
        retrying.stop()

    assert alive == 2
    assert {batch.attempts for batch in workers.batches.list(IngestionBatchFilter(), 0, 50).items} == {3}


def test_stopping_ends_every_worker_thread(workers: Workers) -> None:
    workers.workers.start()
    started = len(worker_threads())

    workers.workers.stop()

    assert (started, worker_threads()) == (2, [])


def test_refuses_fewer_than_one_worker(workers: Workers) -> None:
    with pytest.raises(ValueError, match="count must be at least 1, got 0"):
        IngestionWorkers(workers.ingestion, 0, workers.metrics)
