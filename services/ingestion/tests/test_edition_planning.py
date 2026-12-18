# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_ingestion_batch_queue import FakeIngestionBatchQueue
from support.fake_open_data_source import FakeOpenDataSource
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, EURO_2024, NEXT_COMMIT, WORLD_CUP_2022
from support.open_data_samples import SCHEMAS

from ingestion.domain.edition import Edition
from ingestion.domain.edition_planning import (
    EditionPlan,
    EditionPlanning,
    MalformedMatchesFileError,
    Planning,
    UnknownEditionError,
)
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileMissingError, OpenDataUnavailableError
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter

EDITIONS = (WORLD_CUP_2022, EURO_2024)
NOT_INGESTED = Edition(competition=11, season=90)


@pytest.fixture
def open_data() -> FakeOpenDataSource:
    source = FakeOpenDataSource()
    source.put_matches(COMMIT, 43, 106, [3857256, 3869685])
    source.put_matches(COMMIT, 55, 282, [3943043])
    return source


@pytest.fixture
def batches() -> FakeIngestionBatchQueue:
    return FakeIngestionBatchQueue()


def planning(open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue, commit: str = COMMIT) -> EditionPlanning:
    return EditionPlanning(
        commit, EDITIONS, open_data, batches, RawRecordKeeping(FakeRawObjectStore(), FakeRawRecordStore(), SCHEMAS)
    )


def every_batch(batches: FakeIngestionBatchQueue) -> list[IngestionBatch]:
    return batches.list(IngestionBatchFilter(), offset=0, limit=200).items


def test_planning_an_edition_keeps_one_pending_batch_per_match_at_the_commit(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    result = planning(open_data, batches).plan(WORLD_CUP_2022)

    assert result == Planning(COMMIT, (EditionPlan(WORLD_CUP_2022, created=2, existing=0),))
    assert [(b.match, b.edition, b.commit, b.state, b.attempts) for b in every_batch(batches)] == [
        (3857256, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0),
        (3869685, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0),
    ]


def test_planning_without_an_edition_plans_every_edition_in_order(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    result = planning(open_data, batches).plan()

    assert result.editions == (EditionPlan(WORLD_CUP_2022, 2, 0), EditionPlan(EURO_2024, 1, 0))
    assert (result.created, result.existing) == (3, 0)
    assert [batch.match for batch in every_batch(batches)] == [3857256, 3869685, 3943043]


def test_planning_again_at_the_same_commit_keeps_no_new_batch(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    planning(open_data, batches).plan(WORLD_CUP_2022)
    first = every_batch(batches)

    result = planning(open_data, batches).plan()

    assert result.editions == (EditionPlan(WORLD_CUP_2022, 0, 2), EditionPlan(EURO_2024, 1, 0))
    assert [batch for batch in every_batch(batches) if batch.edition == WORLD_CUP_2022] == first


def test_planning_at_a_new_commit_keeps_the_batches_of_the_new_commit(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    planning(open_data, batches).plan(WORLD_CUP_2022)
    open_data.put_matches(NEXT_COMMIT, 43, 106, [3857256, 3869685, 3869999])

    result = planning(open_data, batches, NEXT_COMMIT).plan(WORLD_CUP_2022)

    assert result == Planning(NEXT_COMMIT, (EditionPlan(WORLD_CUP_2022, 3, 0),))
    assert sorted((batch.match, batch.commit) for batch in every_batch(batches)) == [
        (3857256, COMMIT),
        (3857256, NEXT_COMMIT),
        (3869685, COMMIT),
        (3869685, NEXT_COMMIT),
        (3869999, NEXT_COMMIT),
    ]


def test_a_match_listed_twice_gets_one_batch(batches: FakeIngestionBatchQueue) -> None:
    open_data = FakeOpenDataSource()
    open_data.put_matches(COMMIT, 43, 106, [3857256, 3857256])

    result = planning(open_data, batches).plan(WORLD_CUP_2022)

    assert (result.created, result.existing, len(every_batch(batches))) == (1, 0, 1)


def test_refuses_an_edition_the_service_does_not_ingest_before_reading_the_open_data(
    batches: FakeIngestionBatchQueue,
) -> None:
    with pytest.raises(UnknownEditionError) as refused:
        planning(FakeOpenDataSource(available=False), batches).plan(NOT_INGESTED)

    assert refused.value.code == "ingestion.unknown-edition"
    assert refused.value.detail == "The service does not ingest competition 11 season 90."
    assert every_batch(batches) == []


def test_an_unavailable_open_data_keeps_no_batch(batches: FakeIngestionBatchQueue) -> None:
    with pytest.raises(OpenDataUnavailableError):
        planning(FakeOpenDataSource(available=False), batches).plan()

    assert every_batch(batches) == []


def test_a_missing_matches_file_stops_the_planning_keeping_the_editions_planned_before(
    batches: FakeIngestionBatchQueue,
) -> None:
    open_data = FakeOpenDataSource()
    open_data.put_matches(COMMIT, 43, 106, [3857256])

    with pytest.raises(OpenDataFileMissingError) as missing:
        planning(open_data, batches).plan()

    assert missing.value.file == OpenDataFile.matches(EURO_2024)
    assert [batch.match for batch in every_batch(batches)] == [3857256]


@pytest.mark.parametrize(
    ("content", "message"),
    [
        (b"[{", "the matches file is not JSON"),
        (b'{"match_id": 1}', "the matches file is not a list"),
        (b'[{"match_id": "1"}]', "a Match of the matches file has no integer match_id"),
        (b'[{"match_id": true}]', "a Match of the matches file has no integer match_id"),
        (b'[{"home_team": {}}]', "a Match of the matches file has no integer match_id"),
    ],
    ids=["not JSON", "not a list", "match id as text", "match id as boolean", "without match id"],
)
def test_refuses_a_malformed_matches_file_keeping_no_batch(
    batches: FakeIngestionBatchQueue, content: bytes, message: str
) -> None:
    open_data = FakeOpenDataSource()
    open_data.put_competitions(COMMIT, [WORLD_CUP_2022])
    open_data.put(COMMIT, OpenDataFile.matches(WORLD_CUP_2022), content)

    with pytest.raises(MalformedMatchesFileError, match=message):
        planning(open_data, batches).plan(WORLD_CUP_2022)

    assert every_batch(batches) == []


def test_planning_keeps_the_competitions_and_the_matches_files_as_read(open_data: FakeOpenDataSource) -> None:
    records, objects = FakeRawRecordStore(), FakeRawObjectStore()
    keeping = RawRecordKeeping(objects, records, SCHEMAS)

    EditionPlanning(COMMIT, EDITIONS, open_data, FakeIngestionBatchQueue(), keeping).plan(EURO_2024)

    kept = records.list(RawRecordFilter(), offset=0, limit=50).items
    assert [(record.key.file, record.latest.number, record.latest.commit) for record in kept] == [
        (OpenDataFile.competitions(), 1, COMMIT),
        (OpenDataFile.matches(EURO_2024), 1, COMMIT),
    ]
    assert [keeping.content(record.id, 1) for record in kept] == [
        open_data.read(COMMIT, OpenDataFile.competitions()),
        open_data.read(COMMIT, OpenDataFile.matches(EURO_2024)),
    ]


def test_a_malformed_matches_file_is_kept_as_read(batches: FakeIngestionBatchQueue) -> None:
    open_data, records = FakeOpenDataSource(), FakeRawRecordStore()
    open_data.put_competitions(COMMIT, [WORLD_CUP_2022])
    open_data.put(COMMIT, OpenDataFile.matches(WORLD_CUP_2022), b"[{")
    keeping = RawRecordKeeping(FakeRawObjectStore(), records, SCHEMAS)

    with pytest.raises(MalformedMatchesFileError):
        EditionPlanning(COMMIT, EDITIONS, open_data, batches, keeping).plan(WORLD_CUP_2022)

    assert [record.key.file for record in records.list(RawRecordFilter(), offset=0, limit=50).items] == [
        OpenDataFile.competitions(),
        OpenDataFile.matches(WORLD_CUP_2022),
    ]


def test_an_edition_the_service_does_not_ingest_keeps_no_raw_record(
    open_data: FakeOpenDataSource, batches: FakeIngestionBatchQueue
) -> None:
    records = FakeRawRecordStore()
    keeping = RawRecordKeeping(FakeRawObjectStore(), records, SCHEMAS)

    with pytest.raises(UnknownEditionError):
        EditionPlanning(COMMIT, EDITIONS, open_data, batches, keeping).plan(NOT_INGESTED)

    assert records.list(RawRecordFilter(), offset=0, limit=50).total == 0


def test_a_missing_competitions_file_stops_the_planning_before_any_batch(batches: FakeIngestionBatchQueue) -> None:
    open_data = FakeOpenDataSource()
    open_data.put(COMMIT, OpenDataFile.matches(WORLD_CUP_2022), b'[{"match_id": 1}]')

    with pytest.raises(OpenDataFileMissingError) as missing:
        planning(open_data, batches).plan(WORLD_CUP_2022)

    assert missing.value.file == OpenDataFile.competitions()
    assert every_batch(batches) == []
