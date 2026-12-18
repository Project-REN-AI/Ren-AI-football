# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime, timedelta

import pytest
from support.clock import FakeClock
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, NEXT_COMMIT, WORLD_CUP_2022, ingestion_batch
from support.open_data_samples import BROKEN_EVENTS, BROKEN_EVENTS_ERROR, SCHEMAS
from support.raw_records import match_file

from ingestion.domain.batch_ingestion import BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatchState
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from ingestion.domain.open_data_schema import PASSED, OpenDataSchemas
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
        schemas: OpenDataSchemas = SCHEMAS,
    ) -> None:
        self.batches = batches
        self.open_data = FakeOpenDataSource() if open_data is None else open_data
        self.objects = FakeRawObjectStore() if objects is None else objects
        self.records = FakeRawRecordStore() if records is None else records
        self.keeping = RawRecordKeeping(self.objects, self.records, schemas)
        self.clock = FakeClock(NOW)
        self.ingestion = BatchIngestion(self.batches, self.open_data, self.keeping, self.clock)

    def kept(self) -> list[tuple[OpenDataFileKind, int | None, RawRecordVersion]]:
        """The kind, the Match and the latest version of each Raw Record of a Match kept."""
        page = self.records.list(RawRecordFilter(), 0, 50)
        return [
            (record.key.file.kind, record.key.file.match, record.latest)
            for record in page.items
            if record.key.file.match is not None
        ]

    def matches_file(self) -> RawRecordVersion:
        [record] = self.records.list(RawRecordFilter(kind=OpenDataFileKind.MATCHES), 0, 50).items
        return record.latest

    def published_raw_records(self) -> list[dict[OpenDataFileKind, RawRecordVersion]]:
        """The versions of each IngestionBatchIngested the outbox holds, in the order kept."""
        published: list[OutboxEvent] = []
        self.batches.publish_pending(50, published.extend)
        return [dict(outbox_event.event.raw_records) for outbox_event in published]

    def content(self, kind: OpenDataFileKind, match: int) -> bytes:
        return self.keeping.content(match_file(kind, match).id, 1)


def served(open_data: FakeOpenDataSource, kind: OpenDataFileKind, match: int, commit: str = COMMIT) -> bytes:
    return open_data.read(commit, OpenDataFile.of_match(kind, match))


def test_keeps_the_files_of_the_match_as_raw_records_and_the_batch_ingested() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    worked = ingestion.ingestion.ingest_next()

    assert worked == ingestion.batches.get(batch.id)
    assert ingestion.batches.get(batch.id).state is IngestionBatchState.INGESTED
    assert sorted((kind, match, version.number, version.commit) for kind, match, version in ingestion.kept()) == [
        (OpenDataFileKind.EVENTS, MATCH, 1, COMMIT),
        (OpenDataFileKind.LINEUPS, MATCH, 1, COMMIT),
        (OpenDataFileKind.THREE_SIXTY, MATCH, 1, COMMIT),
    ]
    assert [ingestion.content(kind, MATCH) for kind in MATCH_FILE_KINDS] == [
        served(ingestion.open_data, kind, MATCH) for kind in MATCH_FILE_KINDS
    ]
    assert ingestion.published_raw_records() == [{kind: version for kind, _, version in ingestion.kept()}]


def test_keeps_every_file_of_the_match_passed_by_its_schema() -> None:
    ingestion = Ingestion(FakeIngestionBatchQueue([ingestion_batch(1, match=MATCH)]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    ingestion.ingestion.ingest_next()

    assert {version.validation.passed for _, _, version in ingestion.kept()} == {True}


def test_rejects_the_batch_of_a_file_outside_its_schema_and_keeps_every_file() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)
    ingestion.open_data.put_match_file(COMMIT, "events", MATCH, BROKEN_EVENTS)

    worked = ingestion.ingestion.ingest_next()

    reason = f"The events file of the Match {MATCH} breaks its schema at {BROKEN_EVENTS_ERROR}"
    assert worked == batch.reject(reason)
    assert ingestion.batches.get(batch.id) == batch.reject(reason)
    assert sorted((kind, version.validation.passed) for kind, _, version in ingestion.kept()) == [
        (OpenDataFileKind.EVENTS, False),
        (OpenDataFileKind.LINEUPS, True),
        (OpenDataFileKind.THREE_SIXTY, True),
    ]
    assert ingestion.content(OpenDataFileKind.EVENTS, MATCH) == BROKEN_EVENTS
    assert ingestion.published_raw_records() == []


def test_rejects_the_batch_for_the_first_file_outside_its_schema() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)
    ingestion.open_data.put_match_file(COMMIT, "lineups", MATCH, b'[{"team_id": 1}]')
    ingestion.open_data.put_match_file(COMMIT, "three-sixty", MATCH, b"{}")

    worked = ingestion.ingestion.ingest_next()

    assert worked is not None
    assert (worked.state, worked.reason) == (
        IngestionBatchState.REJECTED,
        f"The lineups file of the Match {MATCH} breaks its schema at /0: 'team_name' is a required property",
    )


def test_judges_a_file_kept_before_by_the_schema_of_now() -> None:
    objects, records = FakeRawObjectStore(), FakeRawRecordStore()
    RawRecordKeeping(objects, records, SCHEMAS).keep(
        OpenDataFile.of_match(OpenDataFileKind.EVENTS, MATCH), COMMIT, BROKEN_EVENTS
    )
    batch = ingestion_batch(1, match=MATCH)
    lenient = OpenDataSchemas({kind: {} for kind in OpenDataFileKind})
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]), objects=objects, records=records, schemas=lenient)
    ingestion.open_data.put_match(COMMIT, MATCH)
    ingestion.open_data.put_match_file(COMMIT, "events", MATCH, BROKEN_EVENTS)

    worked = ingestion.ingestion.ingest_next()

    assert worked == ingestion.batches.get(batch.id)
    assert worked is not None
    assert worked.state is IngestionBatchState.INGESTED
    assert {version.validation.passed for _, _, version in ingestion.kept()} == {True}


def test_keeps_the_matches_file_the_batch_came_from() -> None:
    ingestion = Ingestion(FakeIngestionBatchQueue([ingestion_batch(1, match=MATCH)]))
    ingestion.open_data.put_match(COMMIT, MATCH)

    ingestion.ingestion.ingest_next()

    assert (ingestion.matches_file().commit, ingestion.matches_file().validation) == (COMMIT, PASSED)


def test_rejects_the_batch_of_a_matches_file_outside_its_schema() -> None:
    batch = ingestion_batch(1, match=MATCH, edition=WORLD_CUP_2022)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)
    ingestion.open_data.put(COMMIT, OpenDataFile.matches(WORLD_CUP_2022), b'[{"match_id": 3857256}]')

    worked = ingestion.ingestion.ingest_next()

    assert worked == batch.reject(
        "The matches file of competition 43 season 106 breaks its schema at /0: 'match_date' is a required property"
    )
    assert sorted((kind, version.validation.passed) for kind, _, version in ingestion.kept()) == [
        (OpenDataFileKind.EVENTS, True),
        (OpenDataFileKind.LINEUPS, True),
        (OpenDataFileKind.THREE_SIXTY, True),
    ]


def test_rejects_the_batch_of_a_file_nested_past_the_recursion_limit_and_keeps_it() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)
    nested = b"[" * 100_000 + b"]" * 100_000
    ingestion.open_data.put_match_file(COMMIT, "events", MATCH, nested)

    worked = ingestion.ingestion.ingest_next()

    assert worked is not None
    assert worked.state is IngestionBatchState.REJECTED
    assert ingestion.content(OpenDataFileKind.EVENTS, MATCH) == nested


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

    assert worked == ingestion.batches.get(batch.id)
    assert ingestion.published_raw_records() == [
        {kind: version for kind, match, version in ingestion.kept() if match == MATCH}
    ]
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

    assert (before, after) == (None, ingestion.batches.get(later.id))
    assert after is not None
    assert (after.state, after.attempts, after.reason, after.next_attempt_at) == (
        IngestionBatchState.INGESTED,
        1,
        None,
        None,
    )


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
    assert ingestion.published_raw_records() == []


def test_ingesting_again_after_a_lost_commit_keeps_no_second_version() -> None:
    batch = ingestion_batch(1, match=MATCH)
    open_data = FakeOpenDataSource()
    open_data.put_match(COMMIT, MATCH)
    objects, records = FakeRawObjectStore(), FakeRawRecordStore()
    Ingestion(FakeIngestionBatchQueue([batch]), open_data, objects, records).ingestion.ingest_next()
    redo = Ingestion(FakeIngestionBatchQueue([batch]), open_data, objects, records)

    worked = redo.ingestion.ingest_next()

    assert worked == redo.batches.get(batch.id)
    assert redo.published_raw_records() == [{kind: version for kind, _, version in redo.kept()}]
    assert redo.batches.get(batch.id).state is IngestionBatchState.INGESTED
    assert records.list(RawRecordFilter(), 0, 50).total == 4
    assert [records.versions(match_file(kind, MATCH).id, 0, 50).total for kind in MATCH_FILE_KINDS] == [1, 1, 1]
