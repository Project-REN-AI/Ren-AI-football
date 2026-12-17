# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_raw_object_store import FakeRawObjectStore
from support.raw_object_store_contract import RawObjectStoreContract
from support.raw_records import FIRST_CONTENT

from ingestion.domain.raw_object_store import RawObjectUnavailableError


class TestFakeRawObjectStore(RawObjectStoreContract):
    @pytest.fixture
    def store(self) -> FakeRawObjectStore:
        return FakeRawObjectStore()


def test_an_unavailable_store_keeps_nothing() -> None:
    store = FakeRawObjectStore()
    kept = store.put(FIRST_CONTENT)
    store.available = False

    with pytest.raises(RawObjectUnavailableError):
        store.put(FIRST_CONTENT)
    with pytest.raises(RawObjectUnavailableError):
        store.get(kept.key)
