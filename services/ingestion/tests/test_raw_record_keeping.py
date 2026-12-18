# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_raw_object_store import FakeRawObjectStore
from support.fake_raw_record_store import FakeRawRecordStore
from support.ingestion_batches import COMMIT, EURO_2024, NEXT_COMMIT, WORLD_CUP_2022
from support.open_data_samples import BROKEN_EVENTS_ERROR, SCHEMAS, encoded, events
from support.raw_records import FIRST, FIRST_CONTENT, SECOND, SECOND_CONTENT

from ingestion.domain.open_data_schema import PASSED, SchemaValidation
from ingestion.domain.open_data_source import OpenDataFile, OpenDataFileKind
from ingestion.domain.raw_object_store import RawObjectUnavailableError
from ingestion.domain.raw_record import STATSBOMB, RawRecordKey, RawRecordNotFoundError, RawRecordVersion
from ingestion.domain.raw_record_keeping import RawRecordKeeping
from ingestion.domain.raw_record_store import RawRecordFilter

EVENTS = OpenDataFile.of_match(OpenDataFileKind.EVENTS, 3857256)
BROKEN = SchemaValidation(BROKEN_EVENTS_ERROR)


@pytest.fixture
def objects() -> FakeRawObjectStore:
    return FakeRawObjectStore()


@pytest.fixture
def records() -> FakeRawRecordStore:
    return FakeRawRecordStore()


@pytest.fixture
def keeping(objects: FakeRawObjectStore, records: FakeRawRecordStore) -> RawRecordKeeping:
    return RawRecordKeeping(objects, records, SCHEMAS)


def test_keeps_the_file_of_statsbomb_as_version_1_with_its_content(
    keeping: RawRecordKeeping, records: FakeRawRecordStore
) -> None:
    version = keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)

    [record] = records.list(RawRecordFilter(), 0, 50).items
    assert version == RawRecordVersion(1, COMMIT, FIRST, BROKEN)
    assert (record.key, record.latest) == (RawRecordKey(STATSBOMB, EVENTS), version)
    assert keeping.content(record.id, 1) == FIRST_CONTENT


def test_keeps_a_file_in_the_shape_of_its_schema_as_passed(keeping: RawRecordKeeping) -> None:
    version = keeping.keep(EVENTS, COMMIT, encoded(events(3857256)))

    assert version.validation == PASSED


def test_keeps_a_file_outside_its_schema_with_its_first_error(
    keeping: RawRecordKeeping, records: FakeRawRecordStore
) -> None:
    keeping.keep(OpenDataFile.competitions(), COMMIT, b'[{"competition_id": "43"}]')

    [record] = records.list(RawRecordFilter(), 0, 50).items
    assert record.latest.validation == SchemaValidation("/0: 'season_id' is a required property")
    assert keeping.content(record.id, 1) == b'[{"competition_id": "43"}]'


def test_keeping_the_same_content_again_keeps_no_new_version(
    keeping: RawRecordKeeping, records: FakeRawRecordStore
) -> None:
    keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)

    again = keeping.keep(EVENTS, NEXT_COMMIT, FIRST_CONTENT)

    assert again == RawRecordVersion(1, COMMIT, FIRST, BROKEN)
    assert records.versions(RawRecordKey(STATSBOMB, EVENTS).id, 0, 50).total == 1


def test_new_content_keeps_a_new_version_and_the_content_of_every_version(keeping: RawRecordKeeping) -> None:
    keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)

    second = keeping.keep(EVENTS, NEXT_COMMIT, SECOND_CONTENT)

    record_id = RawRecordKey(STATSBOMB, EVENTS).id
    assert second == RawRecordVersion(2, NEXT_COMMIT, SECOND, BROKEN)
    assert (keeping.content(record_id, 1), keeping.content(record_id, 2)) == (FIRST_CONTENT, SECOND_CONTENT)


def test_an_unavailable_object_store_keeps_no_metadata(
    objects: FakeRawObjectStore, records: FakeRawRecordStore, keeping: RawRecordKeeping
) -> None:
    objects.available = False

    with pytest.raises(RawObjectUnavailableError):
        keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)

    assert records.list(RawRecordFilter(), 0, 50).total == 0


def test_refuses_the_content_of_a_version_no_record_has(keeping: RawRecordKeeping) -> None:
    keeping.keep(EVENTS, COMMIT, FIRST_CONTENT)
    record_id = RawRecordKey(STATSBOMB, EVENTS).id

    with pytest.raises(RawRecordNotFoundError, match=f"The Raw Record {record_id} has no version 2"):
        keeping.content(record_id, 2)


@pytest.mark.parametrize(
    ("file", "edition", "match"),
    [
        (OpenDataFile.competitions(), None, None),
        (OpenDataFile.matches(EURO_2024), EURO_2024, None),
        (OpenDataFile.of_match(OpenDataFileKind.THREE_SIXTY, 3943043), None, 3943043),
    ],
    ids=["competitions", "matches", "three-sixty"],
)
def test_a_file_names_its_edition_or_its_match(file: OpenDataFile, edition: object, match: int | None) -> None:
    assert (file.edition, file.match) == (edition, match)


def test_the_id_of_a_raw_record_follows_its_identity_alone() -> None:
    world_cup = RawRecordKey(STATSBOMB, OpenDataFile.matches(WORLD_CUP_2022))

    assert world_cup.id == RawRecordKey(STATSBOMB, OpenDataFile.matches(WORLD_CUP_2022)).id
    assert (
        len(
            {
                world_cup.id,
                RawRecordKey(STATSBOMB, OpenDataFile.matches(EURO_2024)).id,
                RawRecordKey(STATSBOMB, OpenDataFile.competitions()).id,
                RawRecordKey(STATSBOMB, EVENTS).id,
                RawRecordKey(STATSBOMB, OpenDataFile.of_match(OpenDataFileKind.LINEUPS, 3857256)).id,
            }
        )
        == 5
    )
