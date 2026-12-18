# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Sequence

from fastapi import FastAPI

from ingestion.api.app import CheckedIngestionBatchQueue, CheckedRawRecordStore, create_app, create_management_app
from ingestion.domain.edition import Edition
from ingestion.domain.edition_planning import EditionPlanning
from ingestion.domain.ingestion_batch_queue import IngestionBatchQueue
from ingestion.domain.raw_object_store import RawObjectStore
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordStore
from ingestion.telemetry import Telemetry, configure_telemetry
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT
from support.open_data_samples import SCHEMAS


def ingestion_app(
    telemetry: Telemetry | None = None,
    batches: CheckedIngestionBatchQueue | None = None,
    raw_records: CheckedRawRecordStore | None = None,
    raw_objects: RawObjectStore | None = None,
) -> FastAPI:
    """The application over ``batches``, ``raw_records`` and ``raw_objects``, an empty Fake for each left out,
    exporting through ``telemetry``, one configured from the ``OTEL_*`` variables when left out."""
    records = FakeRawRecordStore() if raw_records is None else raw_records
    return create_app(
        configure_telemetry() if telemetry is None else telemetry,
        FakeIngestionBatchQueue() if batches is None else batches,
        records,
        RawRecordKeeping(FakeRawObjectStore() if raw_objects is None else raw_objects, records, SCHEMAS),
    )


def ingestion_management_app(
    open_data: FakeOpenDataSource,
    batches: IngestionBatchQueue,
    *,
    commit: str = COMMIT,
    editions: Sequence[Edition] = (),
    raw_records: RawRecordStore | None = None,
    raw_objects: RawObjectStore | None = None,
    telemetry: Telemetry | None = None,
) -> FastAPI:
    """The management application planning the ``editions`` at the Open Data ``commit`` read from ``open_data`` into
    ``batches`` and reopening them, keeping the files it reads in ``raw_records`` and ``raw_objects``, an empty Fake
    for each left out, exporting through ``telemetry``, one configured from the ``OTEL_*`` variables when left out."""
    keeping = RawRecordKeeping(
        FakeRawObjectStore() if raw_objects is None else raw_objects,
        FakeRawRecordStore() if raw_records is None else raw_records,
        SCHEMAS,
    )
    return create_management_app(
        configure_telemetry() if telemetry is None else telemetry,
        EditionPlanning(commit, editions, open_data, batches, keeping),
        batches,
    )
