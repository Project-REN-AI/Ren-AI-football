# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_raw_record_store import FakeRawRecordStore
from support.raw_record_store_contract import RawRecordStoreContract


class TestFakeRawRecordStore(RawRecordStoreContract):
    @pytest.fixture
    def store(self) -> FakeRawRecordStore:
        return FakeRawRecordStore()


@pytest.mark.parametrize("reachable", [True, False])
def test_is_ready_while_reachable(reachable: bool) -> None:
    assert FakeRawRecordStore(reachable=reachable).ready() is reachable
