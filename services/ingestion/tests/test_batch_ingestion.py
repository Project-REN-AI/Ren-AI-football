# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime, timedelta

import pytest
from support.clock import FakeClock
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, NEXT_COMMIT, ingestion_batch
from support.raw_records import match_file

from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)
from ingestion.domain.raw_record import RawRecordVersion
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter

NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)
MATCH = 3857256
MATCH_FILE_KINDS = [OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS, OpenDataFileKind.THREE_SIXTY]


class Ingestion:
    """A BatchIngestion over Fakes, with the Open Data, the clock and the stores of the Raw Records it reads and
    keeps in."""

    def __init__(
        self,
        batches: FakeIngestionBatchQueue,
        open_data: FakeOpenDataSource | None = None,
        objects: FakeRawObjectStore | None = None,
        records: FakeRawRecordStore | None = None,
    ) -> None:
        self.batches = batches
        self.open_data = FakeOpenDataSource() if open_data is None else open_data
        self.objects = FakeRawObjectStore() if objects is None else objects
        self.records = FakeRawRecordStore() if records is None else records
        self.keeping = RawRecordKeeping(self.objects, self.records)
        self.clock = FakeClock(NOW)
        self.ingestion = BatchIngestion(self.batches, self.open_data, self.keeping, self.clock)

    def kept(self) -> list[tuple[OpenDataFileKind, int | None, RawRecordVersion]]:
        page = self.records.list(RawRecordFilter(), 0, 50)
        return [(record.key.file.kind, record.key.file.match, record.latest) for record in page.items]

    def content(self, kind: OpenDataFileKind, match: int) -> bytes:
        return self.keeping.content(match_file(kind, match).id, 1)


def served(open_data: FakeOpenDataSource, kind: OpenDataFileKind, match: int, commit: str = COMMIT) -> bytes:
    return open_data.read(commit, OpenDataFile.of_match(kind, match))


def test_keeps_the_files_of_the_match_as_raw_records_and_the_batch_ingested() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    worked = ingestion.ingestion.ingest_next()

    assert worked == batch.ingest()
    assert ingestion.batches.get(batch.id).state is IngestionBatchState.INGESTED
    assert sorted((kind, match, version.number, version.commit) for kind, match, version in ingestion.kept()) == [
        (OpenDataFileKind.EVENTS, MATCH, 1, COMMIT),
        (OpenDataFileKind.LINEUPS, MATCH, 1, COMMIT),
        (OpenDataFileKind.THREE_SIXTY, MATCH, 1, COMMIT),
    ]
    assert [ingestion.content(kind, MATCH) for kind in MATCH_FILE_KINDS] == [
        served(ingestion.open_data, kind, MATCH) for kind in MATCH_FILE_KINDS
    ]


def test_reads_the_files_at_the_commit_of_the_batch() -> None:
    batch = ingestion_batch(1, match=MATCH, commit=NEXT_COMMIT)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(NEXT_COMMIT, MATCH)

    ingestion.ingestion.ingest_next()

    assert {version.commit for _, _, version in ingestion.kept()} == {NEXT_COMMIT}


def test_ingests_a_match_without_360_with_its_events_and_lineups() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH, three_sixty=False)

    worked = ingestion.ingestion.ingest_next()

    assert worked == batch.ingest()
    assert sorted(kind for kind, _, _ in ingestion.kept()) == [OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS]


def test_with_no_batch_due_ingests_nothing() -> None:
    ingested = ingestion_batch(1, match=MATCH, state=IngestionBatchState.INGESTED, attempts=1)
    ingestion = Ingestion(FakeIngestionBatchQueue([ingested]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    assert (ingestion.ingestion.ingest_next(), ingestion.kept()) == (None, [])


def test_leaves_a_batch_until_the_clock_reaches_its_next_attempt() -> None:
    later = ingestion_batch(
        1, match=MATCH, attempts=1, reason="events answered 500", next_attempt_at=NOW + timedelta(minutes=5)
    )
    ingestion = Ingestion(FakeIngestionBatchQueue([later]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    before = ingestion.ingestion.ingest_next()
    ingestion.clock.advance(timedelta(minutes=5))
    after = ingestion.ingestion.ingest_next()

    assert (before, after) == (None, later.ingest())


@pytest.mark.parametrize(
    ("serve", "error"),
    [
        (lambda open_data: setattr(open_data, "available", False), OpenDataUnavailableError),
        (
            lambda open_data: open_data.put(COMMIT, OpenDataFile.of_match(OpenDataFileKind.LINEUPS, MATCH), b"[]"),
            OpenDataFileMissingError,
        ),
    ],
    ids=["open data unavailable", "events missing"],
)
def test_a_failed_read_leaves_the_batch_pending_and_goes_through(
    serve: Callable[[FakeOpenDataSource], None], error: type[Exception]
) -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    serve(ingestion.open_data)

    with pytest.raises(error):
        ingestion.ingestion.ingest_next()

    assert ingestion.batches.get(batch.id) == batch
    assert (batch.state, batch.attempts) == (IngestionBatchState.PENDING, 0)


def test_ingesting_again_after_a_lost_commit_keeps_no_second_version() -> None:
    batch = ingestion_batch(1, match=MATCH)
    open_data = FakeOpenDataSource()
    open_data.put_match(COMMIT, MATCH)
    objects, records = FakeRawObjectStore(), FakeRawRecordStore()
    Ingestion(FakeIngestionBatchQueue([batch]), open_data, objects, records).ingestion.ingest_next()
    redo = Ingestion(FakeIngestionBatchQueue([batch]), open_data, objects, records)

    worked = redo.ingestion.ingest_next()

    assert worked == batch.ingest()
    assert redo.batches.get(batch.id).state is IngestionBatchState.INGESTED
    assert records.list(RawRecordFilter(), 0, 50).total == 3
    assert [records.versions(match_file(kind, MATCH).id, 0, 50).total for kind in MATCH_FILE_KINDS] == [1, 1, 1]
