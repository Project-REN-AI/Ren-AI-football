# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterator
from datetime import timedelta
from uuid import uuid4

import pytest
from support.compose import compose_image
from support.raw_object_store_contract import RawObjectStoreContract
from support.raw_records import FIRST_CONTENT
from testcontainers.community.minio import MinioContainer

from ingestion.domain.raw_object_store import RawObjectNotFoundError, RawObjectUnavailableError
from ingestion.domain.raw_record import RawObject
from ingestion.persistence.minio_raw_object_store import MinioRawObjectStore

UNREACHABLE = "127.0.0.1:1"


@pytest.fixture(scope="module")
def minio() -> Iterator[MinioContainer]:
    with MinioContainer(compose_image("minio")) as container:
        yield container


def store_in_new_bucket(minio: MinioContainer) -> MinioRawObjectStore:
    config = minio.get_config()
    return MinioRawObjectStore(
        config["endpoint"], config["access_key"], config["secret_key"], f"raw-records-{uuid4().hex[:12]}"
    )


class TestMinioRawObjectStore(RawObjectStoreContract):
    @pytest.fixture
    def store(self, minio: MinioContainer) -> MinioRawObjectStore:
        return store_in_new_bucket(minio)


def test_a_store_whose_bucket_does_not_exist_yet_keeps_no_object(minio: MinioContainer) -> None:
    store = store_in_new_bucket(minio)

    with pytest.raises(RawObjectNotFoundError):
        store.get(RawObject.of(FIRST_CONTENT).key)


def test_two_stores_on_one_bucket_share_the_objects(minio: MinioContainer) -> None:
    config = minio.get_config()
    bucket = f"raw-records-{uuid4().hex[:12]}"
    first, second = (
        MinioRawObjectStore(config["endpoint"], config["access_key"], config["secret_key"], bucket) for _ in range(2)
    )

    kept = first.put(FIRST_CONTENT)
    second.put(FIRST_CONTENT)

    assert second.get(kept.key) == FIRST_CONTENT


def test_wrong_credentials_are_unavailable_not_missing(minio: MinioContainer) -> None:
    config = minio.get_config()
    store = MinioRawObjectStore(config["endpoint"], "nobody", "wrong-secret", "raw-records")

    with pytest.raises(RawObjectUnavailableError):
        store.put(FIRST_CONTENT)
    with pytest.raises(RawObjectUnavailableError):
        store.get(RawObject.of(FIRST_CONTENT).key)


def test_an_unreachable_store_is_unavailable() -> None:
    store = MinioRawObjectStore(UNREACHABLE, "minioadmin", "minioadmin", "raw-records", timeout=timedelta(seconds=1))

    with pytest.raises(RawObjectUnavailableError):
        store.put(FIRST_CONTENT)
    with pytest.raises(RawObjectUnavailableError):
        store.get(RawObject.of(FIRST_CONTENT).key)
