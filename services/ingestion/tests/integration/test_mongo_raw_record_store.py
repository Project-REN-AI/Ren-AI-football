# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from typing import Any
from uuid import uuid4

import pytest
from pymongo import MongoClient
from support.compose import compose_image
from support.ingestion_batches import COMMIT
from support.polling import eventually
from support.raw_record_store_contract import EVENTS, RawRecordStoreContract
from support.raw_records import FIRST
from testcontainers.community.mongodb import MongoDbContainer

from ingestion.domain.open_data_schema import PASSED
from ingestion.domain.raw_record import RawObject, RawRecordNotFoundError, RawRecordVersion
from ingestion.domain.raw_record_store import RawRecordFilter
from ingestion.persistence.mongo_raw_record_store import MongoRawRecordStore

UNREACHABLE = "mongodb://127.0.0.1:1/ingestion"


@pytest.fixture(scope="module")
def mongodb() -> Iterator[MongoDbContainer]:
    with MongoDbContainer(compose_image("mongodb")) as container:
        eventually(
            MongoRawRecordStore(f"{container.get_connection_url().rstrip('/')}/ingestion?authSource=admin").ready,
            within=timedelta(seconds=60),
            every=timedelta(milliseconds=200),
        )
        yield container


def store_in_new_database(mongodb: MongoDbContainer) -> MongoRawRecordStore:
    url = mongodb.get_connection_url().rstrip("/")
    store = MongoRawRecordStore(f"{url}/ingestion_{uuid4().hex}?authSource=admin")
    store.create_indexes()
    return store


class TestMongoRawRecordStore(RawRecordStoreContract):
    @pytest.fixture
    def store(self, mongodb: MongoDbContainer) -> MongoRawRecordStore:
        return store_in_new_database(mongodb)


def test_is_ready_while_the_database_answers(mongodb: MongoDbContainer) -> None:
    assert store_in_new_database(mongodb).ready()


def test_is_not_ready_while_the_database_is_unreachable() -> None:
    assert not MongoRawRecordStore(UNREACHABLE).ready()


def test_creating_the_indexes_twice_changes_nothing(mongodb: MongoDbContainer) -> None:
    store = store_in_new_database(mongodb)

    store.create_indexes()

    assert store.ready()


def test_concurrent_keepings_number_every_new_content_once(mongodb: MongoDbContainer) -> None:
    store = store_in_new_database(mongodb)
    contents = [RawObject.of(f"[{number}]".encode()) for number in range(8)]

    with ThreadPoolExecutor(max_workers=8) as pool:
        kept = list(pool.map(lambda content: store.keep(EVENTS, COMMIT, content, PASSED), contents))

    versions = store.versions(EVENTS.id, offset=0, limit=50).items
    assert sorted(version.number for version in kept) == list(range(1, 9))
    assert {version.object for version in versions} == set(contents)
    assert [record.latest.number for record in store.list(RawRecordFilter(), offset=0, limit=50).items] == [8]


def test_concurrent_keepings_of_the_same_content_keep_one_version(mongodb: MongoDbContainer) -> None:
    store = store_in_new_database(mongodb)

    with ThreadPoolExecutor(max_workers=8) as pool:
        kept = set(pool.map(lambda _: store.keep(EVENTS, COMMIT, FIRST, PASSED), range(8)))

    assert kept == {RawRecordVersion(1, COMMIT, FIRST, PASSED)}
    assert store.versions(EVENTS.id, offset=0, limit=50).total == 1


def test_a_record_left_without_a_latest_version_stays_unlisted_until_kept_again(mongodb: MongoDbContainer) -> None:
    url = f"{mongodb.get_connection_url().rstrip('/')}/ingestion_{uuid4().hex}?authSource=admin"
    store = MongoRawRecordStore(url)
    store.create_indexes()
    with MongoClient[dict[str, Any]](url) as client:
        client.get_default_database()["raw_records"].insert_one(
            {"_id": str(EVENTS.id), "source": "statsbomb", "kind": "events", "ids": [3857256], "match": 3857256}
        )
    unlisted = store.list(RawRecordFilter(), offset=0, limit=50)

    store.keep(EVENTS, COMMIT, FIRST, PASSED)

    assert (unlisted.items, unlisted.total) == ([], 0)
    assert [record.latest for record in store.list(RawRecordFilter(), offset=0, limit=50).items] == [
        RawRecordVersion(1, COMMIT, FIRST, PASSED)
    ]


def test_the_largest_64_bit_integers_reach_the_database(mongodb: MongoDbContainer) -> None:
    store = store_in_new_database(mongodb)
    store.keep(EVENTS, COMMIT, FIRST, PASSED)
    largest = 2**63 - 1

    assert store.list(RawRecordFilter(match=largest), offset=0, limit=50).total == 0
    assert store.list(RawRecordFilter(), offset=largest, limit=50).items == []
    assert store.versions(EVENTS.id, offset=largest, limit=50).items == []
    with pytest.raises(RawRecordNotFoundError, match=f"has no version {largest}"):
        store.version(EVENTS.id, largest)
