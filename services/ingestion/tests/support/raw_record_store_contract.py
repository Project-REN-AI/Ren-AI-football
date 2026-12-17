# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from uuid import UUID

import pytest

from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecordNotFoundError, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordFilter, RawRecordStore
from support.ingestion_batches import COMMIT, NEXT_COMMIT
from support.raw_records import COMPETITIONS, EURO_MATCHES, FIRST, SECOND, WORLD_CUP_MATCHES, match_file

EVERY_RECORD = RawRecordFilter()
EVENTS = match_file(OpenDataFileKind.EVENTS, 3857256)


class RawRecordStoreContract:
    """Behaviour every RawRecordStore keeps; a subclass named ``Test*`` provides the ``store`` fixture, an empty
    store."""

    def test_an_empty_store_lists_no_record(self, store: RawRecordStore) -> None:
        page = store.list(EVERY_RECORD, offset=0, limit=50)

        assert (page.items, page.total) == ([], 0)

    def test_the_first_keeping_is_version_1_with_its_commit_and_object(self, store: RawRecordStore) -> None:
        version = store.keep(EVENTS, COMMIT, FIRST)

        page = store.list(EVERY_RECORD, offset=0, limit=50)
        assert version == RawRecordVersion(1, COMMIT, FIRST)
        assert [(record.id, record.key, record.latest) for record in page.items] == [(EVENTS.id, EVENTS, version)]
        assert store.version(EVENTS.id, 1) == version

    def test_keeping_the_same_content_twice_keeps_one_version(self, store: RawRecordStore) -> None:
        first = store.keep(EVENTS, COMMIT, FIRST)

        again = store.keep(EVENTS, COMMIT, FIRST)

        page = store.versions(EVENTS.id, offset=0, limit=50)
        assert again == first
        assert (page.items, page.total) == ([first], 1)

    def test_the_same_content_at_a_new_commit_keeps_the_version_of_its_first_commit(
        self, store: RawRecordStore
    ) -> None:
        store.keep(EVENTS, COMMIT, FIRST)

        again = store.keep(EVENTS, NEXT_COMMIT, FIRST)

        assert again == RawRecordVersion(1, COMMIT, FIRST)
        assert store.versions(EVENTS.id, offset=0, limit=50).total == 1

    def test_new_content_keeps_a_new_latest_version_and_every_earlier_one(self, store: RawRecordStore) -> None:
        first = store.keep(EVENTS, COMMIT, FIRST)

        second = store.keep(EVENTS, NEXT_COMMIT, SECOND)

        page = store.versions(EVENTS.id, offset=0, limit=50)
        assert second == RawRecordVersion(2, NEXT_COMMIT, SECOND)
        assert (page.items, page.total) == ([first, second], 2)
        assert [record.latest for record in store.list(EVERY_RECORD, offset=0, limit=50).items] == [second]

    def test_earlier_content_again_keeps_no_version_and_the_latest_stays(self, store: RawRecordStore) -> None:
        first = store.keep(EVENTS, COMMIT, FIRST)
        second = store.keep(EVENTS, NEXT_COMMIT, SECOND)

        again = store.keep(EVENTS, NEXT_COMMIT, FIRST)

        assert again == first
        assert store.versions(EVENTS.id, offset=0, limit=50).total == 2
        assert [record.latest for record in store.list(EVERY_RECORD, offset=0, limit=50).items] == [second]

    def test_versions_count_apart_for_each_record(self, store: RawRecordStore) -> None:
        lineups = match_file(OpenDataFileKind.LINEUPS, 3857256)
        store.keep(EVENTS, COMMIT, FIRST)
        store.keep(EVENTS, COMMIT, SECOND)

        version = store.keep(lineups, COMMIT, SECOND)

        assert version == RawRecordVersion(1, COMMIT, SECOND)

    def test_lists_by_kind_competition_season_and_match(self, store: RawRecordStore) -> None:
        keys = [
            match_file(OpenDataFileKind.THREE_SIXTY, 20),
            EURO_MATCHES,
            match_file(OpenDataFileKind.EVENTS, 20),
            WORLD_CUP_MATCHES,
            match_file(OpenDataFileKind.EVENTS, 10),
            COMPETITIONS,
            match_file(OpenDataFileKind.LINEUPS, 10),
        ]
        for key in keys:
            store.keep(key, COMMIT, FIRST)

        page = store.list(EVERY_RECORD, offset=0, limit=50)

        assert [record.key for record in page.items] == [
            COMPETITIONS,
            match_file(OpenDataFileKind.EVENTS, 10),
            match_file(OpenDataFileKind.EVENTS, 20),
            match_file(OpenDataFileKind.LINEUPS, 10),
            WORLD_CUP_MATCHES,
            EURO_MATCHES,
            match_file(OpenDataFileKind.THREE_SIXTY, 20),
        ]

    @pytest.mark.parametrize(
        ("record_filter", "expected"),
        [
            (
                RawRecordFilter(match=10),
                [match_file(OpenDataFileKind.EVENTS, 10), match_file(OpenDataFileKind.LINEUPS, 10)],
            ),
            (RawRecordFilter(kind=OpenDataFileKind.MATCHES), [WORLD_CUP_MATCHES]),
            (RawRecordFilter(match=10, kind=OpenDataFileKind.LINEUPS), [match_file(OpenDataFileKind.LINEUPS, 10)]),
            (RawRecordFilter(match=30), []),
        ],
        ids=["match", "kind", "match and kind", "no record matches"],
    )
    def test_lists_only_the_records_the_filter_keeps(
        self, store: RawRecordStore, record_filter: RawRecordFilter, expected: list[object]
    ) -> None:
        for key in [
            COMPETITIONS,
            WORLD_CUP_MATCHES,
            match_file(OpenDataFileKind.EVENTS, 10),
            match_file(OpenDataFileKind.LINEUPS, 10),
            match_file(OpenDataFileKind.EVENTS, 20),
        ]:
            store.keep(key, COMMIT, FIRST)

        page = store.list(record_filter, offset=0, limit=50)

        assert ([record.key for record in page.items], page.total) == (expected, len(expected))

    def test_pages_the_records_with_offset_and_limit_and_counts_them_all(self, store: RawRecordStore) -> None:
        for match in range(1, 6):
            store.keep(match_file(OpenDataFileKind.EVENTS, match), COMMIT, FIRST)

        page = store.list(EVERY_RECORD, offset=1, limit=2)

        assert ([record.key.file.match for record in page.items], page.total) == ([2, 3], 5)

    def test_pages_the_versions_with_offset_and_limit_and_counts_them_all(self, store: RawRecordStore) -> None:
        contents = [RawObject.of(f"[{number}]".encode()) for number in range(1, 6)]
        for content in contents:
            store.keep(EVENTS, COMMIT, content)

        page = store.versions(EVENTS.id, offset=1, limit=2)

        assert ([version.number for version in page.items], page.total) == ([2, 3], 5)
        assert [version.object for version in page.items] == contents[1:3]

    def test_refuses_the_versions_of_an_id_no_record_has(self, store: RawRecordStore) -> None:
        store.keep(EVENTS, COMMIT, FIRST)

        with pytest.raises(RawRecordNotFoundError, match=str(UUID(int=7))):
            store.versions(UUID(int=7), offset=0, limit=50)

    @pytest.mark.parametrize(("record_id", "number"), [(UUID(int=7), 1), (EVENTS.id, 2), (EVENTS.id, 0)])
    def test_refuses_a_version_the_record_does_not_have(
        self, store: RawRecordStore, record_id: UUID, number: int
    ) -> None:
        store.keep(EVENTS, COMMIT, FIRST)

        with pytest.raises(RawRecordNotFoundError, match=str(record_id)):
            store.version(record_id, number)
