# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from datetime import UTC, datetime, timedelta

import pytest
from support.clock import FakeClock
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, NEXT_COMMIT, WORLD_CUP_2022, ingestion_batch
from support.open_data_samples import BROKEN_EVENTS, BROKEN_EVENTS_ERROR, MATCH_FILES, SCHEMAS, encoded
from support.raw_records import match_file

from ingestion.domain.batch_ingestion import FIRST_RETRY_DELAY, BatchIngestion
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import OutboxEvent
from ingestion.domain.open_data_schema import PASSED, OpenDataSchemas
from ingestion.domain.open_data_source import (
    OpenDataFile,
    OpenDataFileKind,
    OpenDataFileMissingError,
    OpenDataUnavailableError,
)
from ingestion.domain.raw_object_store import RawObjectUnavailableError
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


def unavailable(open_data: FakeOpenDataSource) -> str:
    open_data.available = False
    try:
        open_data.read(COMMIT, OpenDataFile.matches(WORLD_CUP_2022))
    except OpenDataUnavailableError as error:
        return str(error)
    raise AssertionError("the Open Data served the matches")


def test_an_attempt_the_open_data_does_not_serve_retries_the_batch_after_the_first_delay() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    reason = unavailable(ingestion.open_data)

    worked = ingestion.ingestion.ingest_next()

    retried = ingestion_batch(1, match=MATCH, attempts=1, reason=reason, next_attempt_at=NOW + FIRST_RETRY_DELAY)
    assert (worked, ingestion.batches.get(batch.id)) == (retried, retried)
    assert ingestion.ingestion.ingest_next() is None


def test_each_failed_attempt_doubles_the_delay_and_the_third_fails_the_batch_with_the_reason() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    reason = unavailable(ingestion.open_data)
    attempts: list[IngestionBatch | None] = [ingestion.ingestion.ingest_next()]
    for delay in (timedelta(minutes=1), timedelta(minutes=2)):
        ingestion.clock.advance(delay - timedelta(seconds=1))
        attempts.append(ingestion.ingestion.ingest_next())
        ingestion.clock.advance(timedelta(seconds=1))
        attempts.append(ingestion.ingestion.ingest_next())

    assert attempts == [
        ingestion_batch(1, match=MATCH, attempts=1, reason=reason, next_attempt_at=NOW + timedelta(minutes=1)),
        None,
        ingestion_batch(1, match=MATCH, attempts=2, reason=reason, next_attempt_at=NOW + timedelta(minutes=3)),
        None,
        ingestion_batch(1, match=MATCH, state=IngestionBatchState.FAILED, attempts=3, reason=reason),
    ]
    ingestion.clock.advance(timedelta(days=1))
    assert ingestion.ingestion.ingest_next() is None
    assert ingestion.batches.get(batch.id) == attempts[-1]
    assert ingestion.published_raw_records() == []


def test_a_retried_batch_is_ingested_once_the_open_data_serves_it_again() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_match(COMMIT, MATCH)
    unavailable(ingestion.open_data)
    retried = ingestion.ingestion.ingest_next()
    ingestion.open_data.available = True
    ingestion.clock.advance(FIRST_RETRY_DELAY)

    worked = ingestion.ingestion.ingest_next()

    assert retried is not None
    assert worked == ingestion_batch(1, match=MATCH, state=IngestionBatchState.INGESTED, attempts=1)
    assert [kind for kind, _, _ in ingestion.kept()] == MATCH_FILE_KINDS


def test_the_retry_policy_takes_the_attempts_and_the_first_delay_given() -> None:
    batch = ingestion_batch(1, match=MATCH)
    queue = FakeIngestionBatchQueue([batch])
    ingestion = Ingestion(queue)
    reason = unavailable(ingestion.open_data)
    patient = BatchIngestion(
        queue, ingestion.open_data, ingestion.keeping, ingestion.clock, max_attempts=2, first_retry_delay=timedelta(1)
    )

    first = patient.ingest_next()
    ingestion.clock.advance(timedelta(days=1))
    second = patient.ingest_next()

    assert first == ingestion_batch(1, match=MATCH, attempts=1, reason=reason, next_attempt_at=NOW + timedelta(1))
    assert second == ingestion_batch(1, match=MATCH, state=IngestionBatchState.FAILED, attempts=2, reason=reason)


def test_the_delay_doubles_after_each_failed_attempt() -> None:
    batch = ingestion_batch(1, match=MATCH)
    queue = FakeIngestionBatchQueue([batch])
    ingestion = Ingestion(queue)
    unavailable(ingestion.open_data)
    patient = BatchIngestion(queue, ingestion.open_data, ingestion.keeping, ingestion.clock, max_attempts=5)
    delays: list[timedelta] = []
    for _ in range(4):
        before = ingestion.clock.now()
        retried = patient.ingest_next()
        assert retried is not None
        assert retried.next_attempt_at is not None
        delays.append(retried.next_attempt_at - before)
        ingestion.clock.advance(delays[-1])

    assert delays == [timedelta(minutes=minutes) for minutes in (1, 2, 4, 8)]


def test_a_single_attempt_fails_the_batch_at_once() -> None:
    batch = ingestion_batch(1, match=MATCH)
    queue = FakeIngestionBatchQueue([batch])
    ingestion = Ingestion(queue)
    reason = unavailable(ingestion.open_data)
    once = BatchIngestion(queue, ingestion.open_data, ingestion.keeping, ingestion.clock, max_attempts=1)

    assert once.ingest_next() == ingestion_batch(
        1, match=MATCH, state=IngestionBatchState.FAILED, attempts=1, reason=reason
    )


def test_refuses_a_retry_policy_without_attempts() -> None:
    ingestion = Ingestion(FakeIngestionBatchQueue())

    with pytest.raises(ValueError, match="max_attempts must be at least 1, got 0"):
        BatchIngestion(ingestion.batches, ingestion.open_data, ingestion.keeping, ingestion.clock, max_attempts=0)


@pytest.mark.parametrize("missing", [OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS])
def test_a_match_the_open_data_has_no_events_or_lineups_for_fails_the_batch_at_once(
    missing: OpenDataFileKind,
) -> None:
    batch = ingestion_batch(1, match=MATCH, attempts=1, reason="events answered 503", next_attempt_at=NOW)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]))
    ingestion.open_data.put_matches(COMMIT, WORLD_CUP_2022.competition, WORLD_CUP_2022.season, [MATCH])
    for kind in MATCH_FILE_KINDS:
        if kind is not missing:
            ingestion.open_data.put(COMMIT, OpenDataFile.of_match(kind, MATCH), encoded(MATCH_FILES[kind](MATCH)))

    worked = ingestion.ingestion.ingest_next()

    reason = str(OpenDataFileMissingError(COMMIT, OpenDataFile.of_match(missing, MATCH)))
    failed = ingestion_batch(1, match=MATCH, state=IngestionBatchState.FAILED, attempts=2, reason=reason)
    assert (worked, ingestion.batches.get(batch.id)) == (failed, failed)
    assert ingestion.published_raw_records() == []


def test_an_object_store_that_does_not_keep_the_files_leaves_the_batch_as_it_was_and_goes_through() -> None:
    batch = ingestion_batch(1, match=MATCH)
    ingestion = Ingestion(FakeIngestionBatchQueue([batch]), objects=FakeRawObjectStore(available=False))
    ingestion.open_data.put_match(COMMIT, MATCH)

    with pytest.raises(RawObjectUnavailableError):
        ingestion.ingestion.ingest_next()

    assert ingestion.batches.get(batch.id) == batch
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
