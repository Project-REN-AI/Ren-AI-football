# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime, timedelta

import pytest
from opentelemetry.sdk.metrics.export import (
    HistogramDataPoint,
    InMemoryMetricReader,
    Metric,
    MetricsData,
    NumberDataPoint,
)
from opentelemetry.util.types import Attributes
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, RAW_RECORDS, ingestion_batch
from support.open_data_samples import SCHEMAS
from support.polling import eventually

from ingestion.adapters.clock import SystemClock
from ingestion.adapters.ingestion_metrics import IngestionMetrics, MeteredOpenDataSource
from ingestion.adapters.ingestion_workers import IngestionWorkers
from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.telemetry import configure_telemetry

MATCH = 3857256
NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)
EVENTS = OpenDataFile.of_match(OpenDataFileKind.EVENTS, MATCH)
THREE_SIXTY = OpenDataFile.of_match(OpenDataFileKind.THREE_SIXTY, MATCH)
PAUSE = timedelta(milliseconds=10)


@pytest.fixture
def reader() -> InMemoryMetricReader:
    return InMemoryMetricReader()


def metrics_over(reader: InMemoryMetricReader, batches: FakeIngestionBatchQueue) -> IngestionMetrics:
    return IngestionMetrics(configure_telemetry(metric_readers=[reader]).meter_provider, batches)


def metric(reader: InMemoryMetricReader, name: str) -> Metric:
    data: MetricsData | None = reader.get_metrics_data()
    assert data is not None
    [found] = [
        metric
        for resource_metrics in data.resource_metrics
        for scope_metrics in resource_metrics.scope_metrics
        for metric in scope_metrics.metrics
        if metric.name == name
    ]
    return found


def number_points(reader: InMemoryMetricReader, name: str) -> dict[tuple[tuple[str, object], ...], float]:
    return {
        tuple(sorted((point.attributes or {}).items())): point.value
        for point in metric(reader, name).data.data_points
        if isinstance(point, NumberDataPoint)
    }


def duration_points(reader: InMemoryMetricReader) -> list[tuple[int, Attributes]]:
    found = metric(reader, "ingestion.batch.duration")
    assert found.unit == "s"
    return [
        (point.count, point.attributes) for point in found.data.data_points if isinstance(point, HistogramDataPoint)
    ]


def run_one_worker(metrics: IngestionMetrics, batches: FakeIngestionBatchQueue, open_data: FakeOpenDataSource) -> None:
    keeping = RawRecordKeeping(FakeRawObjectStore(), FakeRawRecordStore(), SCHEMAS)
    ingestion = BatchIngestion(batches, MeteredOpenDataSource(open_data, metrics), keeping, SystemClock())
    workers = IngestionWorkers(ingestion, 1, metrics, idle_pause=PAUSE)
    workers.start()
    try:
        eventually(
            lambda: batches.list(IngestionBatchFilter(state=IngestionBatchState.INGESTED), 0, 0).total == 1,
            within=timedelta(seconds=5),
            every=PAUSE,
        )
    finally:
        workers.stop()


def test_counts_the_batches_in_each_state(reader: InMemoryMetricReader) -> None:
    metrics_over(
        reader,
        FakeIngestionBatchQueue(
            [
                ingestion_batch(1),
                ingestion_batch(2),
                ingestion_batch(3, state=IngestionBatchState.INGESTED, attempts=1),
                ingestion_batch(4, state=IngestionBatchState.FAILED, attempts=5, reason="events answered 500"),
            ]
        ),
    )

    batches = metric(reader, "ingestion.batch.count")
    assert batches.unit == "{batch}"
    assert number_points(reader, "ingestion.batch.count") == {
        (("ingestion.batch.state", "PENDING"),): 2,
        (("ingestion.batch.state", "INGESTED"),): 1,
        (("ingestion.batch.state", "REJECTED"),): 0,
        (("ingestion.batch.state", "FAILED"),): 1,
    }


def test_counts_the_events_of_the_outbox_not_published_yet(reader: InMemoryMetricReader) -> None:
    batches = FakeIngestionBatchQueue([ingestion_batch(1), ingestion_batch(2)])
    for _ in range(2):
        batches.work_next(NOW, lambda batch: batch.ingest(RAW_RECORDS))
    batches.publish_pending(1, lambda _events: None)

    metrics_over(reader, batches)

    assert metric(reader, "ingestion.outbox.pending").unit == "{event}"
    assert number_points(reader, "ingestion.outbox.pending") == {(): 1}


def test_times_a_batch_a_worker_ingested_by_its_state(reader: InMemoryMetricReader) -> None:
    batches = FakeIngestionBatchQueue([ingestion_batch(1, match=MATCH)])
    open_data = FakeOpenDataSource()
    open_data.put_match(COMMIT, MATCH)

    run_one_worker(metrics_over(reader, batches), batches, open_data)

    assert duration_points(reader) == [(1, {"ingestion.batch.state": "INGESTED"})]


def test_times_an_attempt_the_open_data_did_not_serve_by_the_state_the_batch_is_kept_in(
    reader: InMemoryMetricReader,
) -> None:
    batches = FakeIngestionBatchQueue([ingestion_batch(1, match=MATCH)])
    keeping = RawRecordKeeping(FakeRawObjectStore(), FakeRawRecordStore(), SCHEMAS)
    ingestion = BatchIngestion(batches, FakeOpenDataSource(available=False), keeping, SystemClock())
    workers = IngestionWorkers(ingestion, 1, metrics_over(reader, batches), PAUSE)
    workers.start()
    try:
        eventually(lambda: bool(duration_points(reader)), within=timedelta(seconds=5), every=PAUSE)
    finally:
        workers.stop()

    assert duration_points(reader) == [(1, {"ingestion.batch.state": "PENDING"})]


def test_times_a_failed_attempt_by_the_type_of_its_error(reader: InMemoryMetricReader) -> None:
    batches = FakeIngestionBatchQueue([ingestion_batch(1, match=MATCH)])
    open_data = FakeOpenDataSource()
    open_data.put_match(COMMIT, MATCH)
    metrics = metrics_over(reader, batches)
    keeping = RawRecordKeeping(FakeRawObjectStore(available=False), FakeRawRecordStore(), SCHEMAS)
    workers = IngestionWorkers(BatchIngestion(batches, open_data, keeping, SystemClock()), 1, metrics, PAUSE)
    workers.start()
    try:
        eventually(lambda: bool(duration_points(reader)), within=timedelta(seconds=5), every=PAUSE)
    finally:
        workers.stop()

    [(count, attributes)] = duration_points(reader)
    assert count >= 1
    assert attributes == {"error.type": "RawObjectUnavailableError"}


def test_counts_the_reads_of_the_open_data_by_kind_and_outcome(reader: InMemoryMetricReader) -> None:
    open_data = FakeOpenDataSource()
    open_data.put(COMMIT, EVENTS, b"[]")
    source = MeteredOpenDataSource(open_data, metrics_over(reader, FakeIngestionBatchQueue()))

    source.read(COMMIT, EVENTS)
    source.read(COMMIT, EVENTS)
    with pytest.raises(OpenDataFileMissingError):
        source.read(COMMIT, THREE_SIXTY)
    open_data.available = False
    with pytest.raises(OpenDataUnavailableError):
        source.read(COMMIT, EVENTS)

    assert metric(reader, "ingestion.open_data.requests").unit == "{request}"
    assert number_points(reader, "ingestion.open_data.requests") == {
        (("ingestion.open_data.outcome", "served"), ("open_data.file.kind", "events")): 2,
        (("ingestion.open_data.outcome", "missing"), ("open_data.file.kind", "three-sixty")): 1,
        (("ingestion.open_data.outcome", "unavailable"), ("open_data.file.kind", "events")): 1,
    }


def test_a_metered_read_returns_the_bytes_served(reader: InMemoryMetricReader) -> None:
    open_data = FakeOpenDataSource()
    open_data.put(COMMIT, EVENTS, b'[{"id": 1}]')

    source = MeteredOpenDataSource(open_data, metrics_over(reader, FakeIngestionBatchQueue()))

    assert source.read(COMMIT, EVENTS) == b'[{"id": 1}]'
